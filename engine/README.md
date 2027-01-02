# PRINCIPIA 仿真引擎

在仓库根目录运行。使用完整 JDK 17 或更高版本，编译目标为 Java 17。PowerShell 用 `./build.ps1 mechanics`，Bash 用 `./build.sh optics`，两边支持相同任务。

| 任务 | 编译与运行范围 |
| --- | --- |
| `mechanics` | foundation + mechanics，运行轧线、交接和存档回归 |
| `optics` | foundation + optics，运行光路、探测器和能量回归 |
| `test` | 分别运行两组独立回归，再用合并库和精密工程库运行调度与测速联调 |
| `core-check` | 只编译新 API、运行时与联调测试，搭配 `build/` 中原有机械、光学、精密工程 Jar 验证；不覆盖旧库 |
| `all` | 另跑机械回放和基准，并在终端打印联合调度基准 |

[离线构建入口](Build.java) 每次使用新的输出目录。完整构建生成 `principia-foundation.jar`、`principia-mechanics.jar`、`principia-optics.jar`，并保留旧入口 `principia-core.jar` 作为合并库。[精密工程](../integrations/precision/) 另行生成 `principia-precision.jar`，需配合机械、光学和底座使用。单科任务只更新对应库和底座。使用时选合并库或底座加学科库，避免重复类。它们都不能直接放入游戏 mods 目录。

## 只更新 Core

先用基线版本运行 `./build.ps1 build`，保留 `build/` 下的独立 Jar。切换到待验证的 Core 后先运行 `./build.ps1 core-check`，再运行 `./build.ps1 test` 做全量回归。Bash 同名任务可用。先全量构建会覆盖基线，失去跨版本对照。`core-check` 只覆盖联调实际使用的二进制接口，不代表任意版本可混装，也不改变 NeoForge 的同版本依赖。

[整机运行时](SCHEDULER.md#machine-runtime) 位于 `engine/runtime`；`industry.core` 是机械引擎的历史包名，不能在其中实现公共调度。更新调度策略不需要给求解器添加生命周期回调。

## 合并旧分支

- 原 `engine/foundation` 分为 [API](api/) 和 [运行时](runtime/)。调度器导入改为 `industry.runtime.SimulationScheduler`，其余接口仍在 `industry.foundation`。机械与光学仅依赖 API。离线入口额外输出 `principia-api.jar` 和 `principia-runtime.jar`，两者合起来就是兼容入口 `principia-foundation.jar`。
- 联调样例移至 [tests/integration](../tests/integration/)。从仓库根目录运行 `./gradlew check` 可验证各子工程的依赖和联合样例。

- 原 `src/main/java/industry/optics` 移至 [optics](optics/src/main/java/industry/optics)，原机械类位于 [mechanics](mechanics/src/main/java/industry/core)，机械包名仍为 `industry.core`。测试和机械存档样本跟随所属模块。
- `Axis`、`Pos`、`Port`、`IndustrialModule`、`Connection` 改从 `industry.foundation` 导入。旧的 Java 调用方需要更新导入并重新编译。原有游戏注册 ID 和快照格式不变。
- 两科都实现 [Simulation](api/src/main/java/industry/foundation/Simulation.java)。本地第 n 刻用 `advance(new SimulationStep(n))` 推进区间 [n, n+1)，每刻 0.05 秒，一格一米。重复或跳过区间会在执行前报错。暂停区域保留自己的刻号。原有 tick 和游戏安全联锁入口继续可用。
- 游戏适配由 mods 工程的三个独立源码集分别编译，服务端世界采样和区块加载策略保留在游戏侧。[跨学科同步提交](SCHEDULER.md) 已可在独立引擎中使用。光学测速和可选安装见 [Plan](../PLAN.md#engine)。

## 首轮验证

以 alpha.22.1 为对照。机械 41 个主用例及附加检查、光学 16 个用例通过。两科的存档恢复测试新增时间步校验。正常与堵转 CSV 逐字节相同。另用旧游戏包与新合并库跑相同的双辊和光源、探测器、吸收器场景，31 刻送料，40 刻恢复，100 刻的轴相位、转速、探测器读数与两套快照一致。

Windows 本地 NeoForge 21.1.228 整包通过隔离服常规、写档、重启读档三轮检查，每轮 13 项。Bash 入口在 Windows Git Bash 下跑过光学测试，Linux Gradle 与双人客户端仍待验证。本轮未发布新游戏版本。
