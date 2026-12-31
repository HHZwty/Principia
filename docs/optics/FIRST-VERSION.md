# 光学引擎 · 第一版

与 `industry.core` 机械内核并列的独立内核，包名 `industry.optics`，不依赖 Minecraft 类。第一版的目标是让“方块化构件通过端口交货光功率”先完整跑通：构件声明输入面、输出面、散射性质和自身能力，引擎负责编译光路、结算每个输入端口的通量与损耗，并按每刻推进热量、工艺剂量和采样读数。

## 构件骨架

`OpticalPart` 是一个不可变 record，与机械 `Part` 一样只保存静态性质：

| 种类 | 输入与输出 | 性质 |
| --- | --- | --- |
| `SOURCE` | 仅从一个面出射 | 满档光谱 `emission`（W）；档位由世界命令设置 |
| `MIRROR` | 两个面之间反射，两面可相同（原路返回）或垂直（转 90°） | 反射率，其余吸收 |
| `SPLITTER` | 入口面、直通对面、转向面；三面可进可出 | 反射比 ≤ 0.5，透射 = 1 − 反射，按反模式计入损耗 |
| `FILTER` | 沿一轴直通两面 | 逐频段透射系数，其余吸收 |
| `LENS` | 沿一轴直通两面 | 焦距（米）、逐频段透射系数；按薄透镜改变光束发散角 |
| `SENSOR` | 沿一轴直通两面 | 采样周期、逐频段耦合/截走系数；读数报告入射光本身 |
| `ABSORBER` | 六面吸收，无出射 | 热容量；吸收能量累积为 `storedJ` 和温升 |
| `PROCESSOR` | 六面吸收，无出射 | `OpticalCapability`（功率门槛、剂量门槛）；达标时累积剂量 |

光用四个固定频段表示（UV、可见、近红外、中红外），每段独立结算。`Spectrum` 同时用于功率向量和逐频段系数。

## 光路编译与求解

1. 结构编辑提交后，为每个可能的出射面建立一条有向通道，沿面法向扫描空格，遇到第一个构件即判定为命中。
2. 命中构件的接受面接收光；不接受的面成为 `BLOCKED`，扫到扫描上限仍未命中成为 `ESCAPED`。扫描距离默认 64 格，可由构造函数设置。
3. 构件的 `links()` 给出“入射面 → 出射面 × 逐频段系数”，把上游出射通道和下游出射通道连成线性方程。
4. 只在结构、光源档位等使结果变化时重解。每个连通分量按频段建立 `(I − S·P)Φ = 注入` 并用带主元的高斯消元求解；无注入的分量直接为零。
5. 分量矩阵奇异（无损自锁回路）时，把该分量标记为 `UNSTABLE`，其注入计入 `Balance.unstable`，不影响其他分量。
6. 场景总账逐频段满足 `emitted = absorbed + blocked + escaped + unstable`，可用 `Balance.conserved(tolerance)` 核对。

构成无源构件时，各入射面的输出系数之和不超过 1，差额由 `OpticalPart.lossFactor(inFace)` 给出并计入吸收。传感器把光截走的那部分计为吸收，但信号采样读数是截走前的入射光束。

## 三种用途如何挂接

- **信号**：`SENSOR` 按 `samplePeriodTicks` 采样，`Reading.sample()` 给出最近一次 `(tick, Spectrum)`。`response` 为 0 时完全不消耗光；非零时按系数截走并计入损耗。
- **热量**：`ABSORBER` 每刻把吸收功率乘以 1/20 秒累积到 `storedJ`，`temperatureC(pos)` 按热容量换算温升（环境温度 20 °C，未建冷却）。
- **切割/雕刻能力**：`PROCESSOR` 只声明 `OpticalCapability(name, requiredPowerW, requiredDoseJ)`。引擎不内置切割规则；当入射总功率达到门槛时把吸收能量累积到剂量，`Reading.ready()` 报告是否攒够剂量。材料变形、工件交接和图案/掩模留给后续材料站或工艺构件。

## 公开接口

```java
OpticalWorld w = new OpticalWorld();
w.place(new Pos(0, 0, 0), OpticalPart.source(Facing.POS_X, Spectrum.of(0, 100, 0, 0)));
w.place(new Pos(2, 0, 0), OpticalPart.absorber(1000));
w.tick();
OpticalWorld.Reading r = w.read(new Pos(2, 0, 0)).orElseThrow();
boolean ok = w.balance().conserved(1e-9);
```

- 结构：`place(pos, part)`、`remove(pos)`、`commit()`、`partsView()`、`part(pos)`。
- 推进：`tick()`、`ticks()`、`setSourceLevel(pos, level)`、`sourceLevel(pos)`。
- 读数：`read(pos)`、`temperatureC(pos)`、`balance()`、`beams()`（有光传播段）、`unstable(pos)`；`networkAt(pos)` 返回完整结构连通分量，`segmentAt(pos)` 返回按观察断点切出的分段；`setBreakpoint(pos, face, enabled)` 设置某条出射连接上的展示断点（不改变求解），分段能量账含边界流入/流出。
- 常量：`DT = 1/20` 秒、`AMBIENT_C = 20`、`DEFAULT_RANGE = 64`。

## 第一版明确的边界

- 不做相干相位、干涉、衍射和波前；四个频段内按同一通量处理。
- 不做透镜聚焦、焦距、光斑包络和孔径几何；透镜留到下一阶段。
- 不做逐刻光束传播延迟或脉冲；光按稳态瞬时结算，能量/剂量逐刻累积。
- 独立内核不依赖 Minecraft；存档/读档已实现（版本 1 二进制快照 + CRC），Minecraft 接入见 [MINECRAFT.md](MINECRAFT.md)。
- 求解器目前是稠密高斯消元，适合第一版原型规模；遇到大网络再按连通分量/稀疏结构优化。
- 工艺头只累积剂量，不改变任何工件；整件交付与材料所有权仍归机械/材料站。

## 测试

在仓库根目录执行 `./build.sh test`，除机械内核外还会运行 `industry.optics.OpticalRegression`。第一版共 14 个光学场景：频段运算、光源-吸收体热量、90° 镜、原路返回镜、滤光、分光、传感器采样与耦合、工艺能力门槛、多光源与拆装、阻挡与逸出、含损耗回路的稳态、透镜聚焦、存档重开、参数校验。每个场景都核对能量守恒。
