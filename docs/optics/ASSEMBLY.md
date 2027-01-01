# 光学组装 · 设计草案

状态：组装里程碑设计，供核心与 Minecraft 接入实现使用。本文定义玩法语义、目录基线、数据边界和分阶段范围；实际注册值以 `industry.optics.assembly.OpticalAssemblies` 为准。

## 1. 目标

把机械模块的“粗加工 → 安装功能细节”思路引入光学，让玩家自己**设计构件**，而不是只摆放八种固定光学方块：

1. 机械加工提供**粗胚**（blank），粗胚只带端口、基础几何、基础材质和有限槽位，不带完整光学性能。
2. 机械或光学加工提供**小原件**（modifier），小原件带有可组合的局部光学/功能效果。
3. 在**装配台**的有限槽位网格中组合粗胚与小原件，一次性**编译**成最终构件。
4. 运行时只读编译后的黑盒性质，不逐层模拟内部结构；构造信息仍保留，供 UI、拆解、蓝图、迁移和重新编译使用。
5. 编译结果包含**静态性质**和可选的**周期函数描述符**；周期调制必须是被动、能量守恒的。

核心循环：

```text
机械加工粗胚/小原件 → 装配台组合 → 预览编译性质 → 放入光路
                                  ↑                 ↓
                              蓝图/重新编译      测量、加工、控制
```

## 2. 数据模型

### 2.1 粗胚 `OpticalBlank`

- `id`：稳定注册 ID（如 `lens_blank`）。
- 基础构件：决定编译后的 `OpticalPart.Kind` 和端口拓扑。
- 装配网格：`gridWidth × gridHeight`，是粗胚记录的一部分；当前目录为 3×3 或 4×4。
- 基础性质：粗胚单独也能编译成可放置的粗糙构件；小原件在此之上修改。
- 兼容性：小原件通过 `allowedKinds` 声明可安装到哪些构件种类。

粗胚的端口拓扑沿用现有 `OpticalPart`：透镜/滤光片/传感器是一条输入输出轴，反射镜/分光器是两个/三个面，吸收体/工艺头六面吸收，光源单面出射。第一版**不**引入任意端口几何，也**不**支持小原件旋转；小原件按固定 `width × height` 放入网格。

### 2.2 小原件 `OpticalModifier`

- `id`：稳定注册 ID（如 `uv_cut_fine`）。
- 网格占地：`width × height`。
- 允许构件：`Set<OpticalPart.Kind>`。
- 效果列表：`List<Effect>`。效果只在**编译时一次性求值**，例如：
  - `ScaleResponse` / `SetResponse`：逐频段乘/设透射或耦合系数；
  - `ScaleCoefficient` / `SetCoefficient`：焦距、反射率、分光比乘/设；
  - `AddHeatCapacity` / `SetHeatCapacity`：热容；
  - `SetSamplePeriod`：传感器采样周期；
  - `SetCapability`：工艺头能力；
  - `SetBeamRadius`：光束半宽；
  - `SetEmission` / `ScaleEmission`：光源光谱；
  - `AddResponseModulation`：附加周期响应描述符（不是静态烘焙）。

小原件不保存自己处于哪个粗胚、也不逐 tick 计算内部光学；运行时只看编译结果。

### 2.3 组合与编译 `OpticalAssembly` / `CompiledOpticalPart`

当前核心结构：

```text
OpticalAssembly(blank, placements=[Placement(modifier, x, y)])
  .compile(face, turn) -> CompiledOpticalPart

CompiledOpticalPart(
    OpticalPart part,                    // 静态黑盒/平均响应，直接给现有 OpticalWorld
    List<ResponseModulation> modulations,// 周期函数描述符，可为空
    OpticalConstruction construction,    // 构造记录，不参与逐 tick 计算
    int compilerVersion                  // 编译器版本
)

OpticalConstruction(
    String blankId,
    List<PlacedModule(modifierId, x, y)>,
    int gridWidth, int gridHeight
)
```

构造检查：

- 小原件必须兼容粗胚种类；
- 放置坐标非负，且不超出网格；
- 任意两个小原件的网格矩形不能重叠；
- 构造时对放置列表按 `(y, x, modifierId)` 排序，效果按该顺序依次应用；因此结果确定，但**不是**任意顺序都等价。目录设计应避免多个小原件竞争设置同一参数。

编译检查：

- 以粗胚为基础，依次应用效果；`OpticalPart` 的最终字段必须合法；
- 只有 `FILTER`、`LENS`、`SENSOR` 可以携带响应调制描述符；
- 若存在调制，要求所有频段的基础响应 ± 幅度之和都落在 `[0,1]`；
- 响应/系数不得出现负值或无源增益。

构造记录只保留 `blankId、modifierId、x、y、gridWidth、gridHeight`；编译结果和构造记录一起保存，运行时不用再遍历小原件。

## 3. 槽位与精度规则

- 每件小原件占网格矩形；不能重叠、不能越界；只能放入兼容的粗胚种类。
- 粗胚的网格大小是 Draconic 式有限升级槽的占格限制。当前核心不额外检查“每种小原件最多几个”或“互斥组”；第一版主要靠网格、兼容性和目录效果避免冲突。后续如需唯一/互斥规则，应在注册表编译校验中增加，而不是只在 UI 隐藏。
- **粗/精两档**对应当前目录中的 `uv_cut` / `uv_cut_fine`、`ir_cut` / `ir_cut_fine`：
  - 当前目录里粗/精档的**光谱效果相同**（选中频段都精确截止，通带无额外损耗）；
  - 精档占地 `1×1`，粗档占地 `2×1`。精档的意义是**同样效果下占用更少槽位**，可以在有限的 3×3/4×4 网格里腾出位置安装增透膜、调制层等；
  - 精度层级由加工方式决定：粗档是机械加工可得的膜层，精档需要更高精度加工。若后续注册表加入旁带泄漏/过渡带差异，以注册表为准。
- 所有被动小原件只能降低/重分配透射与反射；不能产生负吸收或无源增益。
- 目录数值是当前首个可玩版本的基线；如果核心注册表的 ID、占地或数值调整，以 `OpticalAssemblies` 为准，本文档同步表项即可，不阻塞核心实现。

## 4. 目录

### 4.1 粗胚

以下为 `OpticalAssemblies` 中的当前基线。网格越大，可安装的小原件越多。

| ID | 编译类型 / 端口 | 网格 | 基础性质 | 允许的小原件 |
| --- | --- | --- | --- | --- |
| `lens_blank` | `LENS`，1 入 1 出同轴 | 4×4 | 焦距 1.0 m，逐频段透射 0.90 | `uv_cut*`、`ir_cut*`、`anti_reflection`、`focus_*`、`cosine_modulator` |
| `filter_blank` | `FILTER`，1 入 1 出同轴 | 3×3 | 逐频段透射 0.90 | `uv_cut*`、`ir_cut*`、`anti_reflection`、`cosine_modulator` |
| `mirror_blank` | `MIRROR`，主面/转向面 | 3×3 | 反射率 0（未镀膜） | `mirror_coating` |
| `splitter_blank` | `SPLITTER`，入口/直通/转向 | 4×4 | 反射率 0（未镀膜） | `splitter_quarter`、`splitter_half` |
| `sensor_blank` | `SENSOR`，1 入 1 出同轴 | 3×3 | 耦合 0.05（全频段），采样周期 10 刻 | `sensor_high`、`sensor_fast` |
| `absorber_blank` | `ABSORBER`，六面吸收 | 3×3 | 热容 1000 J/K | `thermal_mass` |
| `processor_blank` | `PROCESSOR`，六面吸收 | 4×4 | `cut-thin`（20 W / 5 J） | `capacity_medium`、`capacity_heavy` |
| `source_blank` | `SOURCE`，单出射面，光束半宽 0.05 m | 3×3 | 可见光 100 W | `uv_emitter` |

说明：`mirror_blank`、`splitter_blank` 的未镀膜基体反射率为 0；必须加装对应镀层/分光层后才成为可用的镜子/分光器。其余粗胚不加小原件时也能作为低档构件使用。

### 4.2 小原件

| ID | 占地 | 兼容粗胚 | 效果（当前目录） |
| --- | --- | --- | --- |
| `uv_cut` | 2×1 | 透镜/滤光片 | 逐频段乘 `(0, 1, 1, 1)`：UV 截止，其余不变 |
| `uv_cut_fine` | 1×1 | 透镜/滤光片 | 同 `uv_cut`，精加工紧凑版 |
| `ir_cut` | 2×1 | 透镜/滤光片 | 逐频段乘 `(1, 1, 0, 0)`：近红外、中红外截止 |
| `ir_cut_fine` | 1×1 | 透镜/滤光片 | 同 `ir_cut`，精加工紧凑版 |
| `anti_reflection` | 1×1 | 透镜/滤光片 | 逐频段响应 ×1.05（0.90 → 0.945） |
| `mirror_coating` | 2×1 | 反射镜 | 反射率设为 0.95 |
| `splitter_quarter` | 2×1 | 分光器 | 反射率设为 0.25，透射 0.75 |
| `splitter_half` | 2×2 | 分光器 | 反射率设为 0.50，透射 0.50 |
| `focus_short` | 1×1 | 透镜 | 焦距 ×0.5（1.0 m → 0.5 m） |
| `focus_long` | 1×1 | 透镜 | 焦距 ×2.0（1.0 m → 2.0 m） |
| `sensor_high` | 1×1 | 传感器 | 耦合系数 ×2.0（0.05 → 0.10） |
| `sensor_fast` | 1×1 | 传感器 | 采样周期设为 2 刻 |
| `thermal_mass` | 2×1 | 吸收体 | 热容 +9000 J/K（1000 → 10000 J/K） |
| `capacity_medium` | 2×2 | 工艺头 | 能力设为 `cut-medium`（50 W / 20 J） |
| `capacity_heavy` | 3×2 | 工艺头 | 能力设为 `cut-heavy`（80 W / 80 J） |
| `uv_emitter` | 2×1 | 光源 | 发射光谱设为 UV 100 W（基体可见光 100 W，总功率不变） |
| `cosine_modulator` | 2×2 | 滤光片/透镜/传感器 | 附加周期调制：可见光响应幅度 ±0.05（其他频段 0），周期 20 刻，相位 0 |

说明：当前目录没有硬编码“同一小原件最多 N 个”或互斥组；同属性多个效果按排序后的放置顺序应用，`Set*` 后应用者覆盖前者。后续若增加唯一/互斥/最大数量约束，应同步更新目录和测试。

## 5. 例子

### 5.1 可见光带通滤光片

基体：`filter_blank`（3×3，响应 0.90）。

粗档：

```text
filter_blank (3×3, 0.90)
  + uv_cut (2×1)      → 逐频段 ×(0, 1, 1, 1)
  + ir_cut (2×1)      → 逐频段 ×(1, 1, 0, 0)
编译后：
  UV = 0
  可见 = 0.90
  近红外 = 0
  中红外 = 0
```

精档：

```text
filter_blank (3×3, 0.90)
  + uv_cut_fine (1×1)
  + ir_cut_fine (1×1)
编译后：UV/近红外/中红外 = 0，可见 = 0.90
```

两者当前光谱结果相同；精档用 2 格而不是粗档的 4 格，腾出的空间可以再加 `anti_reflection`（1×1，可见 → 0.945）或 `cosine_modulator`。这就是“过滤红外和紫外的过滤片”的构造示例，也是精度层级在有限槽位中的实际价值。

### 5.2 余弦吸收透镜

```text
lens_blank (4×4, focal 1.0 m, response 0.90)
  + focus_short (1×1)       → focal 0.5 m
  + anti_reflection (1×1)   → response 0.945
  + cosine_modulator (2×2)  → 可见光幅度 ±0.05，周期 20 刻，相位 0
```

编译结果：

- `staticPart`：焦距 0.5 m，可见/其余频段响应 0.945；
- `modulations`：可见光幅度 0.05 的余弦描述符；
- `responseAt(t)`：

```text
visible(t) = 0.945 + 0.05·cos(2πt/20)   // 0.895 … 0.995
其他频段(t) = 0.945
吸收比例 = 1 - responseAt(t)
```

Phase 1/2 运行时使用 `staticPart` 的平均响应 0.945；周期描述符保留在编译结果中，Phase 3 才在运行时按 tick 求值。任何时刻各频段响应都在 `[0,1]`，减少的透射全部计入吸收，不产生光增益。

### 5.3 机械联动

```text
机械轧制/切割 → 粗胚（透镜、滤光片、镜片、传感器壳、工艺头座、光源壳）
机械剪切/冲压 → 薄片、掩膜、镀膜基材
机械轴/飞轮 → 光源泵浦（后续）；机械相位 → 周期调制相位（后续）
             ↘
装配台：粗胚 + 小原件 → 编译构件 → 放入光路
```

第一阶段只要求跑通“机械给出粗胚和小原件 → 装配 → 编译 → 放置”的闭环；轴/相位联动和传感器控制放在 Phase 3。后续若让光源由机械轴驱动，应由泵浦功率决定 `source_blank` 的档位/光谱，不能把 `uv_emitter` 当作无源增益使用。

## 6. 运行时、周期函数与信号边界

- **Phase 1/2**：`CompiledOpticalPart.part` 直接交给现有静态 `OpticalWorld` 求解；`modulations` 只作为描述符保存并用于测试/UI，不影响静态求解。`responseAt(tick)` 已可用于查询瞬时被动响应。
- **Phase 3 周期被动调制**：每个受影响构件在 tick 时求值 `responseAt(tick)`，更新其逐频段响应后重解；相位/计时器写入存档。必须满足：
  - 每个频段 `0 ≤ response ≤ 1`；
  - 吸收/损耗取 `remaining`，功率守恒；
  - 不允许负吸收、无源增益或把调制烘焙成永久增益；
  - 动态网络规模/重解频率有上限，必要时限制同一网络的动态构件数。
- **信号/控制**：传感器测到的光强可以驱动控制信号（红石、机械制动/阀门等），这是独立于光功率守恒的信号层；**光强不能无代价地放大成光功率**。主动光输出必须声明外部泵浦/机械功率来源，明确排除在“被动组装”之外。
- 周期函数只用目录内置的参数化描述符，不支持玩家任意公式；这样可测试、可存档、可平衡。
- 周期至少为 2 刻；`periodTicks == 1` 会退化成常数偏移，和“baseline 为平均响应”的约定矛盾，因此由核心拒绝。

## 7. 存档、蓝图与迁移

- 新快照同时保存 `construction`（粗胚 ID、网格尺寸、小原件 ID/x/y）和编译结果（`part`、`modulations`、`compilerVersion`）。
- 核心已提供 `OpticalAssemblyIO.encode/decode`（格式版本 1）做上述二进制往返；读取时校验字段和调制范围，不查询当前目录，因此旧编译结果可以在规则改变后继续使用。不在目录里的构造记录仍可读取用于展示/迁移，重新编译时才按当前目录校验。
- 旧版本存档（没有 assembly 记录）照常加载：其中的普通 `OpticalPart` 视为**已编译的 legacy 构件**，不因缺少粗胚/小原件而失效；UI 可标记“无构造记录/仅性质”。
- 读取时若 `compilerVersion` 与当前规则一致，直接使用已存编译性质；若规则版本变化，**默认保留旧编译结果**（保证存档行为不变），只有玩家显式点击“重新编译”才按新规则重算并显示差异，不自动改变旧机器性能。
- 蓝图只导出 `construction`（可加粗胚/小原件清单），不携带热量、剂量、采样保持值、相位等运行状态；导入后重新编译，并明确提示编译器版本/性质差异。
- 构造记录用于 UI 展示、拆解返还和教程；运行时性能只取决于编译后的黑盒，不随小原件层数增长而逐 tick 变慢（动态描述符除外）。

## 8. 范围边界

本里程碑明确**不做**：

- 不在每个 tick 模拟粗胚内部各层小原件的传播；编译后只看黑盒性质。
- 不支持小原件旋转、任意端口几何、任意空间图案/扫描/脉冲/相干光学；端口沿用现有 `OpticalPart` 拓扑。
- 不做无源增益、负吸收、免费光源或玩家任意函数；只有目录中的被动描述符，主动/信号能力后续单独定义能量来源。
- 不把 Phase 3 周期调制塞进 Phase 1/2 的静态 `OpticalPart`；Phase 1/2 只存储描述符。
- 不在 Phase 2 做生存配方平衡/完整经济链；Minecraft 垂直切片先是创造模式可用的粗胚、小原件、装配台、编译和放置。
- 不做完整测试台认证、蓝图 UI 和旧规则自动迁移；分别在 Phase 4 完成。

## 9. 分阶段实施与任务分配

### Phase 1：核心模型与测试（`task-1`，核心开发）

- 实现 `industry.optics.assembly`：`OpticalBlank`、`OpticalModifier`、占格/兼容校验，`OpticalAssembly` 编译、`CompiledOpticalPart`、`ResponseModulation`、`OpticalConstruction`、编译器版本、目录。
- 静态编译输出现有 `OpticalPart`；保留周期描述符，并提供 `responseAt(tick)`；不改变现有静态求解。
- 新增 `OpticalAssemblyRegression` 并接入 `build.sh`；覆盖目录、网格重叠/越界、种类不匹配、粗/精占地、UV+IR 滤光、余弦描述符、响应范围、构造记录、编译器版本；保持现有 40+17 项通过。

### Phase 2：Minecraft 装配台垂直切片（`task-3`，需 Phase 1）——已完成垂直切片

- 创造模式物品：八种粗胚、小原件；装配台菜单/屏幕：网格预览、可放/不可放提示、编译预览、取出编译构件。
- 放置编译构件入 `OpticalData`/`OpticalWorld`；存档保存构造记录 + 编译快照；旧普通光学方块不变。
- 只做垂直切片：不做平衡配方、自动装配、蓝图；共享文件修改先与 Lead 对齐。
- 已完成：创造模式粗胚/小原件物品、装配台菜单/屏幕、编译构件物品与方块、构造/快照持久化、按朝向重编译与旧快照回退、光路/护目镜/断点接入、资源与语言。

### Phase 3：运行时周期调制与信号/控制（新任务，需 Phase 1）

- 扩展运行时按 tick 评估 `ResponseModulation`（先 cosine，可加 step），保存相位/计时器；每 tick 重解并核对能量守恒、热/剂量积分。
- 传感器读数接信号输出（红石/比较器或机械控制口），光强→控制信号；光功率主动增益另行设计，不在本阶段偷偷实现。

### Phase 4：蓝图、标准化与旧存档迁移（新任务，需 Phase 2）

- 构造记录导入/导出蓝图、重新编译差异、测试台验收/光学标准件、旧 `compilerVersion` 的显式迁移 UI；不自动覆盖旧编译结果。
