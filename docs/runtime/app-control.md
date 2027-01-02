# 十、应用控制（快捷功能 › 应用控制 + `proc:stop:` 动作）

**一格三档、一张页面加一条直落动作**：网格里那一格叫「应用控制」，点它先弹一层菜单
（打开应用 / 结束应用 / 结束前台应用）。前两档进的是**同一张**「选择应用」页 —— 差别只有一个：
确认之后写成 `app:<目标>` 还是 `proc:stop:[<userId>@]<包名>`；第三档不挑应用，点一下直接写成
`proc:stop:foreground`，执行那一刻才读前台包名。页面、搜索、定位、确认键、空态全部是
「选择应用」那一份实现，没有第二套。

- **第三档为什么是独立动作而不是特殊包名**：包名在配置里是身份，界面要按它念应用名、查图标。
  放一个占位串进去，取名字与图标的地方就得各自加「是不是占位」的判断；独立成
  `Action.ProcessForeground` 之后，编译器会在每一处 `when` 上点名漏掉的分支。

- **入口那一格**（`ActionCatalog.APP_CONTROL_TILE` = `appctl:`）**永不写进配置**：它是关卡标记，
  下面菜单的前两行（`appctl:open` / `appctl:stop`）也只是「去挑什么」的标记；第三行的 token
  直接就是 `proc:stop:foreground`。`STEP_GROUPS` / `BRANCH_GROUPS` 都**原样保留这一格**：
  点开菜单后，三行各自可以成为一步，分别落成 `app:<目标>`、`proc:stop:[<userId>@]<包名>` 与
  `proc:stop:foreground`。
- **菜单里的勾**由 `ActionCatalog.isBound` 判：打开那行认 `app:` / `window:` / 快捷方式，
  结束那行认 `proc:stop:`，结束前台那行只认 `proc:stop:foreground` —— 三行互斥，同一颗键的
  同一档只会亮一行。前两行比的是「绑的是哪一族」，第三行按整串比较。
  **第三档行尾没有右箭头**：点它就是完整动作，不换页（另两档进「选择应用」页）。
- **三行各有独立的图标身份**：随机图标配色按 `ImageVector.name` 取色，第三行用
  `apps-off`，不再与「结束应用」的 `category-minus` 同色。
- **前台那一档的写法** `proc:stop:foreground`（`Action.ProcessForeground`）：它不存包名。
  执行时由宿主读**全屏前台应用**的包名与用户（`MiniWindowLauncher.foregroundStopTarget()`，从
  `getAllTopAppInfos()` 取第一条非小窗项，并读取 `OplusAppInfo.userId`），再交给
  `platform.stopPackage(pkg, userId)`。收起态小窗可能仍报 `windowingMode=1`，所以小窗判据同时
  看 `extension.flexibleTaskState == 1`；小窗与它后面的全屏应用同时在场时，不会把小窗当目标。
  读不到前台、或前台是该用户下的默认桌面（按目标用户解析
  `ACTION_MAIN + CATEGORY_HOME`，不写死包名）时，报
  `NO_FOREGROUND_APP`「桌面上没有可结束的应用」；**读不到**与**那一刻没有对象**分开，
  前者归 `UNKNOWN`。
- **带目标的动作是 `proc:stop:[<userId>@]<包名>`**（`Action.Process`，保存包名与用户）。
  老配置里的裸包名仍按主用户解析；界面挑中分身时写入 `userId@` 前缀。原来那一档 `proc:start:`
  已删：它与「打开应用」（`app:`）做的是同一件事，两格并排只会让人以为两者有区别。
  老配置里残留的 `proc:start:` 由 `parseProcess` 按「认不出」处理（落 `None`，不凭空执行）。
- **写盘只有一处**：两张页面共用的那颗确认键（`onAppPicked`）。它按 `AppPickerState.stopApp`
  选 token，然后走与其它动作同一条 `writeToken` 路径 —— 「绑到哪颗键的哪一档」仍由入口带下去的
  `BindingTarget` 决定。
- **点行不写盘**：这一页先「选中」，确认键才落盘。结束那一趟不挑界面（`AppPickerState.appOnly`：
  点一行就是选中、没有二级页、菜单里也没有「以小窗口打开」）。
- **结束用的是 `system_server` 的身份**（`bridge/ProcessBridge`）：宿主只发一条广播（与系统开关
  同一条通道），注入侧先调 AMS 的 `forceStopPackage(pkg, userId)`。宿主跑在 `platform_app` 域，
  别的应用的进程它既看不见也停不掉；而模块本来就注入在 `system_server`（uid 1000）里。
  原先那一套「`am force-stop` → 按 `ps` 捞残留 pid → `kill -9` → 再核一遍」的 shell 串整条删掉。
- **`forceStopPackage` 只对普通应用落地，常驻应用要补一刀**（真机 PLK110 / ColorOS 17 实测）：
  微信那条走到 `OPM: handleAppExit … FORCE STOP`、进程真没了；而 `com.android.systemui` 的
  `pkgFlags` 带 **PERSISTENT**，AMS 已经打印 `Force stopping com.android.systemui … (system)`、
  进程一动没动。所以停完再按名字捞一遍 pid，用 `Process.killProcess`（就是 AMS 自己收进程那个
  `kill(pid, SIGKILL)`；`system_server` 的 `CapEff` 带 `CAP_KILL`）补杀剩下的。
- **成败判据落在注入侧**：补刀前后各读一遍 `/proc/<pid>/cmdline` 与 `/proc/<pid>/status` 的 UID，
  按「同包名且同用户」筛选，把「杀了几个、还剩几个」写进日志。主用户与分身同包名但 UID 不同，
  不能只按 `/proc` 进程名补刀，否则会误杀另一份。
  常驻应用被真杀掉之后系统会**立刻**把它重新拉起来（新 pid），所以判据是「我停的那一刻它退出没退出」，
  不是「这个包还有没有进程」。补杀前**逐个复核进程名与用户**：pid 会被回收再分配给别的进程。
- **不停本模块 / 宿主 / 系统自身**：`ProcessBridge.isForbidden` 是唯一判据 —— 宿主那一侧调它是为了
  按下去就给出提示，注入侧再核一次（广播的载荷不能当可信输入）。判据里必含 `android`：那一次执行
  就在 `system_server` 里跑，停它等于整机重启。
- **宿主那一侧只发不等**：广播是单向的，`ProcessAction` 不报「已执行」—— 成败由注入侧落日志。
  `proc:stop:foreground` 带前台任务的用户；显式 `proc:stop:` 也把配置里的目标用户一起带下去，
  主应用与分身按同一套 `AppIdentity` 身份处理。
- **「显示失效应用」按这一趟分档**（`AppPickerState.stopApp` / `showUnopenable`）：**打开**那一趟
  菜单里有这一项（默认关 = 默认不显示），关着时空态那句话指回它；**结束**那一趟没有这一项、
  也不读它 —— 一律全列（停掉一个没有启动图标的应用正是它的用处）。行尾的「不可打开」标签同样
  **只挂在打开那一趟**：那一趟可能把它们藏起来，看得见时得知道点下去会失败；结束那一趟不挂。
- **两个显示开关都只是过滤，不参与取清单**（`AppPickerUiState.shown`）：清单**一次取全**
  （`loadLaunchableApps`：有启动图标那一批 + 模块 + `getInstalledApplications` 补回的其余应用），
  每一行带两档事实 —— `LaunchableApp.byDefault`（默认档该不该列）与 `launchable`（点不点得开）。
  `显示系统应用` 放 `byDefault == false` 那一批，`显示失效应用` 放 `launchable == false` 那一批，
  结束那一趟两者全放。**拨开关不查盘、不重查、不换缓存**。
  两条判据**各管一维、取交集**（`AppPickerState.includesIconless` / `includesUnopenable`，唯一实现）：
  一行要同时过两关才留下 —— 拨「显示失效应用」不会顺带放出没有启动图标的那一批。
  · 为什么改：上一版把这两个开关做成「取哪一档清单」的输入（`includeAll`），拨开关等于换查询 +
  把清单打回加载态 + 换一份缓存，而这三笔账跨趟残留（`lastMode` / `cachedAppsIncludeAll` / 重查失败
  又一次没人看得见的日志）。任一处对不上，用户看到的就是**开关按了没反应**；结束那一趟更直接 ——
  `stopApp` 没进取法，它拿到的仍是精简那份，要停没有启动图标的应用时清单里压根没有它们。
  · 全量取法付得起这笔账，靠的是「点不点得开」不再逐包 [`AppEntry.resolve`]（几百次 binder），
  而是 `AppEntry.launchablePackages` 一次问全机（三次 bulk 意图查询），判据仍是同一份
  `isLaunchable`，外加那份 `ApplicationInfo` 上的 `FLAG_HAS_CODE`。
  · `AppPickerState.stopApp` 因此**必须是 compose 状态**：`shown` 是 `derivedStateOf`，它读的是
  「这一趟是不是结束」，而这一位是在组合之外改的 —— 普通 `var` 时那次改写不会让缓存失效，
  「结束那一趟全列」的算法会跟着上一趟留下来。
- **两档只认自己那一族**（`SettingsPage.appPickerSelectedTarget`）：键上绑的是 `proc:stop:` 时，
  进「打开应用」那一趟既不点亮那一行、也不滚过去；反过来 `app:` 进「结束」那一趟同理。
- **熄屏起界面先点屏，只有一处判据**（`AppLauncher.wakeBeforeLaunch`）：`startActivity` 不点亮屏幕，
  灭屏下按这一颗键等的就是那一屏，所以起界面之前问一次 `PowerManager.isInteractive`，灭着才发
  `wakeUp`（`@hide`，靠宿主的 `DEVICE_POWER`，与「电源键」那一档共用 `requestWake`）。
  两条路都走它：`app:` 普通启动（应用面板挑的那一批）一律点，`oplus:` 内置特性按
  `RomProfile.BuiltIn.wakeScreen` 那一位点（相机 / 计算器登记了，录屏不登记 —— 按它不是为了看那一屏）。
  点不亮不拦着启动：界面在幕后起来总比连起都不起好，失败只落一行日志。
  **`window:` 小窗那一趟不在其列**（`MiniWindowLauncher` 自己起，没接这一处）。
  取证与「锁屏上显不显示得出来」是另一件事：那取决于目标清单里有没有 `showWhenLocked`，
  见 `docs/device/actions/lock-screen.md` 四十五。
- **搜索框的占位带条数**（`搜索应用 (42)`，两页共用 `PickerSearchBand` 的那一个 `count`）：
  只在**搜索框空着**时才加 —— 一有输入，那行字读的是「你在搜什么」，再挂个数字会被当成搜出来的
  条数；`null` / 0 也不加（清单还没读到时不摆一个 `(0)`）。句式收在
  `common_search_count_format` 一处（`bridge-api/src/main/res/values/strings.xml`）。条数从哪来：选择应用读 `appPickerUi.shown.size`；
  应用组件那一页的清单在**页内容那棵树**里 `remember`，顶栏那条带子读不到，所以由页面在
  清单到手那一刻写到页面对象上（`AppPickerState.activityCount`）。
