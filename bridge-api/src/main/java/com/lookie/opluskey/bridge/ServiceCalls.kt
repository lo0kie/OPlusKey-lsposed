package com.lookie.opluskey.bridge

import com.lookie.opluskey.core.log.XLog
import com.lookie.opluskey.core.reflect.Reflect

/**
 * 在 system_server 里按名字取服务、按「名字 + 参数个数」调方法的两个小工具。
 *
 *  单列一个 object 的理由是**归属**：这两件事不属于「切开关」—— 别的注入侧调用（状态栏 / 小窗）
 *  要按名字调服务时也用它们。
 */
object ServiceCalls {
    /** system_server 自己的 uid —— 造 AttributionSource / 传包名时都用它。 */
    private const val SYSTEM_UID = 1000

    /** 造 `AttributionSource` 时的 attribution tag —— 系统身份调蓝牙那几个方法时**必须**给一个。 */
    private const val ATTRIBUTION_TAG = "opluskey"

    /**
     * 按服务名取**可反射的对象**（取不到返回 `null`）。
     *
     *  注入侧拿到的是两种东西：
     *   · 跑在 system_server 里的服务（wifi / connectivity / window / uimode / bluetooth_manager）——
     *     拿到的就是实现类本身（`Binder` 子类），反射直接能调；
     *   · 跑在**别的进程**里的服务（nfc 在 `com.android.nfc`、phone 在 `com.android.phone`）—— 拿到的
     *     是 `BinderProxy`，**它上面一个业务方法都没有**（只有 `transact`），反射必然「没命中」
     *     （真机实测：`isEnabled/0：BinderProxy 上没有这个方法`）。这种要过一遍 AIDL 的
     *     `Stub.asInterface(binder)` 才变成接口对象。
     *
     * @param name `ServiceManager` 里的名字（`service list` 那份）
     * @param iface AIDL 接口全名，用来找它的 `$Stub`（`android.nfc.INfcAdapter`）
     */
    fun service(
        loader: ClassLoader,
        name: String,
        iface: String,
    ): Any? {
        val binder =
            Reflect
                .findClass(loader, Framework.Calls.SERVICE_MANAGER)
                ?.let { Reflect.callStatic(it, Framework.Calls.GET_SERVICE, name) }
        if (binder == null) {
            XLog.w("取不到服务 $name")
            return null
        }
        if (!binder.javaClass.name.contains("BinderProxy")) return localService(loader, name, iface, binder)
        return proxyService(loader, name, iface, binder)
    }

    /**
     * 本进程里拿到的就是实现类本身（不是 `BinderProxy`）。
     *
     *  主判据：直接返回即可 —— 但个别 ROM 会再包一层（反射看不到业务方法），所以返回之前先试一次
     *  `asInterface`：命中的通常还是它自己，包了壳的会换成接口对象；两种都没坏处，失败就原样返回。
     */
    private fun localService(
        loader: ClassLoader,
        name: String,
        iface: String,
        binder: Any,
    ): Any {
        val localStub = Reflect.findClass(loader, "$iface\$Stub")
        val viaStub = localStub?.let { Reflect.callStatic(it, Framework.Calls.AS_INTERFACE, binder) }
        if (viaStub != null) {
            XLog.d("$name 是本地服务对象，asInterface 兜底命中")
            return viaStub
        }
        XLog.d("$name 是本地服务对象，asInterface 兜底未命中，原样返回")
        return binder
    }

    /** 别的进程里的服务（拿到的是 `BinderProxy`）：过一遍 `Stub.asInterface`，取不到就原样返回。 */
    private fun proxyService(
        loader: ClassLoader,
        name: String,
        iface: String,
        binder: Any,
    ): Any {
        val stub = Reflect.findClass(loader, "$iface\$Stub")
        if (stub == null) {
            XLog.w("$name 是 BinderProxy，但找不到 $iface\$Stub")
            return binder
        }
        return Reflect.callStatic(stub, Framework.Calls.AS_INTERFACE, binder) ?: binder
    }

    /**
     * 造一个 `AttributionSource`（uid 1000、包名 `android`、tag `opluskey`）。
     *
     *  蓝牙那几个方法在 Android 13+ 上都改成了 `enable(AttributionSource)` /
     *  `disable(AttributionSource, boolean)` —— 无参 / 只有一个 boolean 的几版已经删掉了。
     *  **tag 不能是 null**：系统身份调会被 `checkCallingAttributionSource` 直接拒
     *  （真机实测 `IllegalArgumentException: System generic caller must set the Attribution tag`）。
     */
    fun attributionSource(
        loader: ClassLoader,
        packageName: String = "android",
    ): Any? {
        val cls =
            Reflect.findClass(loader, "android.content.AttributionSource") ?: run {
                XLog.w("找不到 android.content.AttributionSource")
                return null
            }
        runCatching {
            return cls
                .getConstructor(Int::class.java, String::class.java, String::class.java)
                .newInstance(SYSTEM_UID, packageName, ATTRIBUTION_TAG)
        }.onFailure { XLog.w("AttributionSource 三参构造不可用：${it.javaClass.simpleName}") }
        return runCatching {
            val builderCls = Reflect.findClass(loader, "android.content.AttributionSource\$Builder")
            if (builderCls == null) {
                XLog.w("找不到 AttributionSource\$Builder")
                return null
            }
            val builder = builderCls.getConstructor(Int::class.java).newInstance(SYSTEM_UID)
            val setPackageName = builderCls.getMethod("setPackageName", String::class.java)
            Reflect.invokeOrThrow(builder, setPackageName, packageName)
            runCatching {
                val setAttributionTag = builderCls.getMethod("setAttributionTag", String::class.java)
                Reflect.invokeOrThrow(builder, setAttributionTag, ATTRIBUTION_TAG)
            }
            val build = builderCls.getMethod("build")
            Reflect.invokeOrThrow(builder, build)
        }.onFailure {
            XLog.w("AttributionSource.Builder 也不可用：${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull()
    }

    /** 「调到了」的凭据 —— 方法本身返回 void 时返回值是 null，不能拿它当失败判据。 */
    class Called(
        val value: Any?,
    )

    /**
     * 调一个方法：按顺序试几组实参，第一组能命中的就调。
     *
     * @return 命中且调用成功 = [Called]（里带着返回值，void 方法里是 null）；没命中 / 抛异常 = null
     */
    fun call(
        target: Any,
        name: String,
        vararg argSets: List<Any?>,
    ): Called? {
        val sets = if (argSets.isEmpty()) arrayOf(emptyList<Any?>()) else argSets
        for (args in sets) {
            val m = Reflect.methodByNameAndArity(target.javaClass, name, args.size) ?: continue
            val result = Reflect.invoke(target, m, *args.toTypedArray())
            if (result is Reflect.InvokeResult.Ok) return Called(result.value)
            val failure = (result as Reflect.InvokeResult.Failed).error
            // 真正的拒绝原因在 cause 里（`InvocationTargetException` 自己的 message 恒为 null）
            val cause = Reflect.deepestCause(failure)
            XLog.w("调 $name/${args.size} 被拒：${cause.javaClass.simpleName}: ${cause.message}")
            //  **目标方法自己抛的**（`InvocationTargetException`）= 真被拒（权限 / 状态不对），
            //  换一组实参也一样，直接收工。其余失败是「这组实参对不上这个方法」——
            //  继续试下一组：候选表存在的意义就是同一个方法在别的 ROM 上签名不同。
            if (failure is java.lang.reflect.InvocationTargetException) return null
        }
        // 一个候选都没命中：把接收者是谁打出来 —— 是「服务对象不对」还是「签名不对」一眼能分
        XLog.w("$name/${sets.firstOrNull()?.size ?: 0}：${target.javaClass.simpleName} 上没有这个方法")
        return null
    }
}
