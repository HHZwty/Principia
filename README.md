# PRINCIPIA · 工业原理

[项目简介 · 第二版（可独立转发）](docs/PRINCIPIA-v2.md) · [蓝图与封装路线](PLAN.md#packaging)

**M2 试玩 · Minecraft 1.21.1 + NeoForge 21.1.228**：[手持仪表、区块联锁、双人退料、工件识别、连轧与构建说明](mods/README.md)。放入 `mods` 的是 `principia-0.1.0-alpha.22.1+mc1.21.1.jar`，不是 `principia-core.jar`。参见[更新日志](CHANGELOG.md)和 [M2 验收记录](docs/m2/ACCEPTANCE.md)。

[引擎拆分与迁移说明](engine/README.md) · Foundation 提供坐标、端口与时间协议，机械和光学分别编译。下方命令只生成 Java 库，游戏端开发版已拆分为三个 NeoForge 包，见 [M2.8 安装与验收](mods/PACKAGING.md)。

[M1 验收与接口迁移](docs/m1/REPORT.md) · [存档与恢复示例](engine/mechanics/src/test/java/industry/core/SaveChecks.java)

[M1 首轮 · 调辊隙与标准物品交接](docs/m1/PRODUCTS.md)

[统一端口与转速表用法](docs/m05/PORTS.md) · [M0.5 迁移对照](docs/m05/REPORT.md) · Git 标签 v0.0.2-m05

[开发路线](PLAN.md) · [M0 实验报告](docs/m0/REPORT.md) · [性能原始数据](docs/m0/baseline.csv)

[协作规范与提交示例](CONTRIBUTING.md) · [PR 模板](.github/pull_request_template.md)

## 仓库结构

| 路径 | 内容 |
| --- | --- |
| [engine/api](engine/api/) · [engine/runtime](engine/runtime/) | 共享坐标、端口和时钟协议，调度和状态提交 |
| [engine/mechanics](engine/mechanics/) · [engine/optics](engine/optics/) | 两套纯 Java 求解器，互不依赖 |
| [mods/foundation](mods/foundation/) · [mods/mechanics](mods/mechanics/) · [mods/optics](mods/optics/) | NeoForge 公共入口、机械与光学适配，底座必装，两个学科各自编译、按需安装 |
| [integrations](integrations/) | 跨学科设备与依赖约定 |
| [tests/integration](tests/integration/) · [tests/gametest](tests/gametest/) | 纯 Java 联合回放和独立游戏测试模组 |
| [docs](docs/) | 验收记录与设计资料 |

材料、流体、热学和核工程各自预留了引擎与适配目录，首个样例落地后再加入构建。

从仓库根目录运行 `./gradlew build` 验证引擎，无需游戏环境。单科可用 `./gradlew :engine:optics:check` 或 `./gradlew :engine:mechanics:check`。首次运行需要下载 Gradle 9.2.1。联合回归入口为 `./gradlew :tests:integration:check`。Windows PowerShell 可将 `./gradlew` 换为 `./gradlew.bat`。现有离线脚本仍可单独使用。

旧分支迁移时，原 `minecraft/src/main/java/principia` 下的 Optical 系列放入 `mods/optics`，轧机和传动放入 `mods/mechanics`。注册入口、观察和护目镜等共用代码及资源放入 `mods/foundation`。机械与光学适配器移入各自的子包，原有 `principia:*` 游戏 ID 不变。三包构建用 `./gradlew -Pgame :mods:build`，离线对照合包用 `./mods/build-local.ps1`。

## 本地运行独立内核

在仓库根目录使用 PowerShell 和 JDK 17 或更新版本。构建脚本优先读取 -Jdk 参数、JAVA_HOME、工作区相邻的 tools/jdk，最后在 PATH 查找。仅使用 JDK 自带工具，目标为 Java 17，无需在线下载依赖。

~~~powershell
./build.ps1 build    # 生成 build/principia-core.jar
./build.ps1 mechanics # 只构建底座和机械，运行机械回归
./build.ps1 optics    # 只构建底座和光学，运行光学回归
./build.ps1 test     # 运行全部回归场景，失败返回非零退出码
./build.ps1 replay   # 生成 build/rolling.csv 与 build/stall.csv
./build.ps1 bench    # 生成 build/baseline.csv
./build.ps1 all      # 顺序执行测试、回放和基准
~~~

光学引擎第一版是与机械内核并列的独立内核，见 [光学引擎第一版](docs/optics/FIRST-VERSION.md)；8 种光学方块、扳手读数与存档接入见 [Minecraft 接入](docs/optics/MINECRAFT.md)。回归随 `./build.sh test` 一起运行。

场景搭建见 [Scenes.java](engine/mechanics/src/test/java/industry/core/Scenes.java)，仿真入口见 [Workshop.java](engine/mechanics/src/main/java/industry/core/Workshop.java)。place/remove 只登记编辑，读取新结构前显式调用 commit() 或 tick()。只在 feedOne 返回 true 时扣料。用 pendingOutputs 查看出料，preview 预览，预留空间后 confirm 确认，或 reclaim 取回工件。旧回放的 drainOutputs 已限制为包内使用。

## 不同开发环境的注意事项

原交付按 Windows PowerShell 与离线库目录（`D:\mc\libraries`、`D:\1.21.1\libraries`）描述；在 Linux 等环境复用已有缓存时，注意以下差异。完整记录与验证结果见 [DEV-ENV.md](DEV-ENV.md)。

- **JDK**：内核以 `--release 17` 编译并保持 Java 17 兼容，JDK 17 及以上均可；模组侧需要 JDK 21。脚本未设置 `JAVA_HOME` 时只查找工作区相邻的 `tools/jdk`，若 JDK 放在别处（如工作区的 `java21/current`）需先自行导出 `JAVA_HOME`。
- **内核构建**：`./build.ps1` 在无 PowerShell 的环境不可用，改用新增的 `./build.sh`，参数与行为相同（`build|test|mechanics|optics|replay|bench|all`）。
- **模组构建**：`mods/build-local.ps1` 依赖本机已安装的客户端/服务端库和 Windows 路径，Linux 上通常没有这些目录；改用 `./gradlew --offline -Pgame :mods:build`（Gradle 9.2.1 + ModDevGradle），产物在 `mods/build/libs/principia-<版本>+mc1.21.1.jar`。Gradle 需要写 `~/.gradle` 缓存，在受限沙箱中要放宽写权限。
- **NeoForge 版本**：Windows 隔离服和本地构建使用 21.1.228，Gradle 保留光学线缓存配置 21.1.252 / ModDevGradle 2.0.147。详见 [Linux 构建说明](DEV-ENV.md)。
- **资源脚本**：仍由 `python3 mods/tools/assets.py` 生成（依赖 Pillow）；科学检查环境见工作区的 `.venv`，与 Windows 路径无关。

## 版本管理

共同开发基线为 `origin/develop`，旧的 `milestone/m2-neoforge` 已合入，历史可从 `develop` 追溯。已有克隆先确认远端指向 `HHZwty/Principia`，更新远端引用后从 `origin/develop` 新建功能分支，PR 目标选择 `develop`。

`main` 只收已验收的大版本。新功能从最新的 `origin/develop` 开 `feature/<名称>` 短分支，测试和 PR 互审通过后再合入 `develop`；积累较大变动且稳定后再合入 `main`。prototype-pre-m0 对应原始代码，v0.0.1-m0 对应第一份可复现实验基线。对照旧版时可用 git worktree add --detach ../principia-reference v0.0.1-m0，避免覆盖当前工作。build 目录只放本地结果，里程碑数据保存到 docs 下的独立目录。

M2 的试玩包可先在开发分支打注释标签，不等同于 main 的里程碑验收。每次发包同步更新 `CHANGELOG.md`、试玩说明与此处的文件名。版本以 `mods/foundation/src/main/resources/META-INF/neoforge.mods.toml` 的 `version` 为准，Gradle 与离线脚本都读取该值并追加 `+mc1.21.1`。运行内核回归、资源检查、模组构建与隔离 GameTest 后，对确认过的提交打 `v<版本号>` 标签；不覆盖已发布标签，不把 JAR 放进 Git。预览版基线 `v0.1.0-alpha.5`；工程观测版 `v0.1.0-alpha.7`，四面轧制与输送带版 `v0.1.0-alpha.9`，机械剪板机版 `v0.1.0-alpha.10`，双轴旋剪版 `v0.1.0-alpha.11`，剪板机控制台与自动送料版 `v0.1.0-alpha.12`，带传动与多机架轧制版 `v0.1.0-alpha.13`，无级变速箱版 `v0.1.0-alpha.14`，双架连轧版 `v0.1.0-alpha.15`，多架连轧版 `v0.1.0-alpha.16`，工件识别版 `v0.1.0-alpha.17`，双人工位操作版 `v0.1.0-alpha.18`，跨区块安全版 `v0.1.0-alpha.19`，手持仪表版 `v0.1.0-alpha.20`，机械与光学集成版 `v0.1.0-alpha.20.1`，机械负载台版 `v0.1.0-alpha.21`，引导与齿辊版 `v0.1.0-alpha.22`，输送带诊断版 `v0.1.0-alpha.22.1`。alpha.6 和 alpha.8 的计划内容合入 alpha.9，没有单独发包。
