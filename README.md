# 快捷建筑 1.1.10

该正式版沿用 1.1.10-test7 功能。寻路方块的 Xaero 小地图路径点只新增。删除单块或整线均保留原集合中的路径点，既有旧归档保留原状。同一集合的同一坐标只自动新增一次。

十个游戏版本均已由用户确认正常。1.21.10 的水平校准经用户复测正常。

在对应的 `versions/1.1.10/mc*` 工程，通过 PowerShell（命令外壳）执行 `./gradlew.bat test build --offline`。运行包和源码归档生成在各工程的 `dist` 目录。如果本地依赖未缓存，去掉离线参数。旧发布脚本仅用于 1.1.9 历史归档。

<img src="assets/confirmed/quick-build-approved.png" width="160" alt="快捷建筑正式图标">

用户于 2026-12-03 确认发布。支持1.20.1、1.20.4、1.21.1、1.21.4、1.21.8、1.21.10、1.21.11、26.1.2、26.2、26.3。各版完整代码在versions/1.1.10/mc对应版本，安装目标共11个实例。

保留建筑、蓝图、移动、删除法杖、生成箱、照明及信标等功能。生成箱仅由法杖任务生成。各版最新已验收修复分别保留；正式图标复用assets/confirmed中的用户确认原图，不重新设计。

每版的Minecraft（我的世界）、Java（爪哇）、Fabric Loader（模组加载器）、Fabric API（应用程序接口）、Fabric Loom（构建插件）、Gradle（构建工具）及Yarn Mappings（命名映射）情况见该版VERSION_INFO.md；实际安装信息见docs/INSTALLATION_TARGETS.json。

26 系列、1.21.10 和 1.21.11 使用 Java 25 构建，其余使用 Java 21 构建。各游戏版本使用自己的目标 Java 版本。

源码、原始图标、全部材质模型、八语言翻译、组件接入文档和针对性测试均保留，可继续修改和增加组件。本地编译JAR依赖置于各版libs；其他声明依赖可由Gradle下载，H盘共享依赖缓存保留。构建产物／测试世界／项目缓存可重新生成，不属于源码。

工具环境路径可按本机安装调整；脚本默认GRADLE_USER_HOME=H:/CodexWork/q5-gradle-cache，Java临时目录=H:/CodexWork/q5-settings-runtime-tmp，避免构建缓存增长到C盘。

Windows（视窗系统）源码布局：辅助模块的物理目录为auxiliary，以避开Windows保留名AUX；Java历史包名保留aux，不影响运行接口和存档。请保留该兼容布局并通过Gradle构建。源码归档中的虚拟ZIP路径仍对应二进制包名。
