# 光学引擎的 Minecraft 接入

第一版接入沿用机械侧的“区块内独立求解、服务端持有真值、方块只作外壳”的边界。方块、方块实体与数据见 `minecraft/src/main/java/principia/` 下的 `OpticalBlock`、`OpticalBlockEntity`、`OpticalData`、`OpticalComponent`。

## 方块

| 方块 ID | 默认朝向 | 默认档位 | 档位（扳手潜行右键循环） |
| --- | --- | --- | --- |
| `principia:optical_source` | 点击面为出射面 | 100% | 0% / 50% / 100%（100 W 中红外） |
| `principia:optical_mirror` | 点击面为主面 | 反射 1.0 | 主面固定；潜行右键循环转向面 |
| `principia:optical_splitter` | 点击面为入射面 | 反射 0.5 | 主面固定；潜行右键循环转向面 |
| `principia:optical_filter` | 点击面为光轴 | 全通 | 全通 / 可见+近红外 / 中红外 |
| `principia:optical_lens` | 点击面为光轴 | 焦距 1.0 m | 0.5 / 1.0 / 2.0 m |
| `principia:optical_sensor` | 点击面为光轴 | 耦合 0（只读） | 0 / 5% / 25% |
| `principia:optical_absorber` | 六面吸收 | 热容 1000 J/K | 100 / 1000 / 10000 J/K |
| `principia:optical_processor` | 六面吸收 | cut-medium | cut-thin 20 W/5 J、cut-medium 50 W/20 J、cut-heavy 80 W/80 J |

- 空手右键或观察扳手右键：打印状态、入射/出射/吸收功率、主光束光斑半宽；吸收体另有储热与温度，传感器打印最近一次采样，工艺头打印剂量与能力就绪状态。
- 已放置后潜行右键：反射镜/分光器循环转向面；其余种类在合法档位间循环。
- 方块朝向由 `facing` 决定，反射镜/分光器的第二个面由 `turn` 决定；模型资源由 `minecraft/tools/assets.py` 生成。

## 数据与推进

- `OpticalData` 是 `SavedData`，每个区块保存一个 `OpticalWorld`（带区块坐标边界）。光束离开所在区块即逸出，**不做跨区块直连**，也不为光学强制加载区块。
- `OpticalBlock` 放置/破坏时调用 `OpticalData.sync/remove`；`OpticalBlockEntity.onLoad` 在区块加载时重新登记方块。`OpticalData.tick` 每刻按实际方块校正结构、提交编辑、推进求解与热量/剂量/采样。
- 世界存档使用 `OpticalWorld.snapshot/restore` 的版本化二进制快照，保留构件参数、光源档位、热量、剂量、传感器采样和区块边界；读档后自动重解一次光路。
- 观测扳手的模式与机械共用；`MillTool` 在 `OpticalBlock` 上执行读取或档位/转向循环，不会落入机械工位逻辑。

## 与其他构件的边界

- 与机械构件共用同一格点、区块边界和 `SavedData` 生命周期；光路求解独立于 `Workshop` 的传动链，不把光功率算进转速/扭矩。
- 光源目前是独立的创造光源，尚未从相邻传动轴取功率；传感器读数已可由扳手/空手读取并保留采样周期，尚未接回 `Port.Signal` 或红石。
- 工艺头按能力门槛累积剂量并报告 `ready()`；切割/雕刻材料、掩模与工件交付尚未接入材料工位。
- 光束传播段由核心 `beams()` 暴露，供后续客户端渲染或护目镜模块使用；第一版没有新增网络包、HUD 或方块渲染。
