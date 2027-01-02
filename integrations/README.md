# 跨学科拓展

这里收纳同时依赖多个学科的专用设备。通用时钟和物理量协议留在 [engine/api](../engine/api/)，统一调度由 [engine/runtime](../engine/runtime/) 负责。仅在测试中使用的组合保留在 [tests/integration](../tests/integration/)。

| 候选目录 | 依赖 | 首个验收场景 |
| --- | --- | --- |
| [precision](precision/) | 机械、光学 | 遮光盘随轴转动，通过探测器脉冲计数测速。仪表不直接读取轴速 |
| [power](power/) | 机械、流体、热学 | 水流通过叶片施加轴矩，核对动力来源、方向和轴功 |

`:integrations:precision` 已接入纯 Java 构建，尚无独立游戏拓展包。材料、流体、热学和核工程也随首个求解器接入，沿用 `engine/<学科>` 与 `mods/<学科>` 的分层。
