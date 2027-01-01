# PRINCIPIA · 工业原理

[项目简介 · 第二版（可独立转发）](docs/PRINCIPIA-v2.md) · [蓝图与封装路线](PLAN.md#packaging)

**M2 试玩 · Minecraft 1.21.1 + NeoForge 21.1.228**：[手持仪表、区块联锁、双人退料、工件识别、连轧与构建说明](minecraft/README.md)。放入 `mods` 的是 `principia-0.1.0-alpha.20+mc1.21.1.jar`，不是 `principia-core.jar`。参见[更新日志](CHANGELOG.md)。

独立机械仿真内核的最近验收版为 M1 · v0.0.4-m1。下方命令仅构建和测试内核。

[M1 验收与接口迁移](docs/m1/REPORT.md) · [存档与恢复示例](src/test/java/industry/core/SaveChecks.java)

[M1 首轮 · 调辊隙与标准物品交接](docs/m1/PRODUCTS.md)

[统一端口与转速表用法](docs/m05/PORTS.md) · [M0.5 迁移对照](docs/m05/REPORT.md) · Git 标签 v0.0.2-m05

[开发路线](PLAN.md) · [M0 实验报告](docs/m0/REPORT.md) · [性能原始数据](docs/m0/baseline.csv)

## 本地运行独立内核

在仓库根目录使用 PowerShell 和 JDK 17 或更新版本。构建脚本优先读取 -Jdk 参数、JAVA_HOME、工作区相邻的 tools/jdk，最后在 PATH 查找。仅使用 JDK 自带工具，目标为 Java 17，无需在线下载依赖。

~~~powershell
./build.ps1 build    # 生成 build/principia-core.jar
./build.ps1 test     # 运行全部回归场景，失败返回非零退出码
./build.ps1 replay   # 生成 build/rolling.csv 与 build/stall.csv
./build.ps1 bench    # 生成 build/baseline.csv
./build.ps1 all      # 顺序执行测试、回放和基准
~~~

场景搭建见 [Scenes.java](src/test/java/industry/core/Scenes.java)，仿真入口见 [Workshop.java](src/main/java/industry/core/Workshop.java)。place/remove 只登记编辑，读取新结构前显式调用 commit() 或 tick()。只在 feedOne 返回 true 时扣料。用 pendingOutputs 查看出料，preview 预览，预留空间后 confirm 确认，或 reclaim 取回工件。旧回放的 drainOutputs 已限制为包内使用。

## 版本管理

`main` 只收已验收的大版本。新功能从 `develop` 开短分支，测试和 PR 互审通过后再合入 `develop`；积累较大变动且稳定后再合入 `main`。prototype-pre-m0 对应原始代码，v0.0.1-m0 对应第一份可复现实验基线。对照旧版时可用 git worktree add --detach ../principia-reference v0.0.1-m0，避免覆盖当前工作。build 目录只放本地结果，里程碑数据保存到 docs 下的独立目录。

M2 的试玩包可先在开发分支打注释标签，不等同于 main 的里程碑验收。每次发包同步更新 `CHANGELOG.md`、试玩说明与此处的文件名。版本以 `minecraft/src/main/resources/META-INF/neoforge.mods.toml` 的 `version` 为准，Gradle 与离线脚本都读取该值并追加 `+mc1.21.1`。运行内核回归、资源检查、模组构建与隔离 GameTest 后，对确认过的提交打 `v<版本号>` 标签；不覆盖已发布标签，不把 JAR 放进 Git。预览版基线 `v0.1.0-alpha.5`；工程观测版 `v0.1.0-alpha.7`，四面轧制与输送带版 `v0.1.0-alpha.9`，机械剪板机版 `v0.1.0-alpha.10`，双轴旋剪版 `v0.1.0-alpha.11`，剪板机控制台与自动送料版 `v0.1.0-alpha.12`，带传动与多机架轧制版 `v0.1.0-alpha.13`，无级变速箱版 `v0.1.0-alpha.14`，双架连轧版 `v0.1.0-alpha.15`，多架连轧版 `v0.1.0-alpha.16`，工件识别版 `v0.1.0-alpha.17`，双人工位操作版 `v0.1.0-alpha.18`，跨区块安全版 `v0.1.0-alpha.19`，手持仪表版 `v0.1.0-alpha.20`。alpha.6 和 alpha.8 的计划内容合入 alpha.9，没有单独发包。
