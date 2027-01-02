# 光学组装 · 设计草案

状态：组装里程碑设计，供核心与 Minecraft 接入实现使用。本文定义玩法语义、目录基线、边缘接口/转换、数据边界和分阶段范围；实际注册值以 `industry.optics.assembly.OpticalAssemblies` 为准。当前进度：Phase 1、Phase 2、Phase 2.5 已完成；运行时调度骨架（脏区块/按需状态/传感器到期表/求解统计）已落地；Phase 3 周期调制、信号与有源转换待做；Phase 4 待做。

## 1. 目标

把机械模块的“粗加工 → 安装功能细节”思路引入光学，让玩家自己**设计构件**，而不是只摆放八种固定光学方块：

1. 机械加工提供**粗胚**（blank），粗胚只带端口、有限边缘插槽、基础几何、基础材质和有限槽位，不带完整光学性能。
2. 机械或光学加工提供**小原件**（modifier），小原件带有可组合的局部光学/功能效果。
3. 在**装配台**的有限槽位网格中组合粗胚与小原件，一次性**编译**成最终构件。
4. 运行时只读编译后的黑盒性质，不逐层模拟内部结构；构造信息仍保留，供 UI、拆解、蓝图、迁移和重新编译使用。
5. 编译结果包含**静态性质**和可选的**周期函数描述符**；周期调制必须是被动、能量守恒的。

核心循环：

```text
机械加工粗胚/小原件 → 装配台组合（网格 + 边缘插槽） → 预览编译性质 → 放入光路
                                  ↑                 ↓
                              蓝图/重新编译      测量、加工、控制
```

## 2. 数据模型

### 2.1 粗胚 `OpticalBlank`

- `id`：稳定注册 ID（如 `lens_blank`）。
- 基础构件：决定编译后的 `OpticalPart.Kind` 和端口拓扑。
- 装配网格：`gridWidth × gridHeight`，是粗胚记录的一部分；当前目录为 3×3 或 4×4。
- **固定端口** `basePorts`：粗胚自带的接口，每个固定端口占用一个边缘插槽；角色、接口域、方向、等级和插槽位置固定。
- **自由边缘插槽** `edgeSockets`：粗胚边缘上有限个可安装接口的位置（`EdgeSide` N/E/S/W + 沿边 `offset`），可接受一个或多个接口域（`InterfaceDomain`：OPTICAL、ELECTRICAL、MECHANICAL、POWER、THERMAL、SIGNAL），带等级 `grade`。边缘插槽**不占内部网格格子**，但每个插槽只能绑定一个接口；固定端口会先占用其插槽。
- 基础性质：粗胚单独也能编译成可放置的粗糙构件；小原件在此之上修改。
- 兼容性：小原件通过 `allowedKinds` 声明可安装到哪些构件种类。

粗胚的固定光线端口沿用现有 `OpticalPart`：透镜/滤光片/传感器为 W0 光输入 + E0 光输出；反射镜为 W0/E0 双向；分光器为 W0/E0/N0 双向；吸收体/工艺头为 W0 光输入；光源为 E0 光输出。第一版**不**引入任意端口几何，也**不**支持小原件旋转；小原件按固定 `width × height` 放入网格。边缘插槽只是有限的外部接口位置，不是可占用网格；它是装配体对外暴露的逻辑接口视图，不要求与现有 `OpticalPart` 的六个物理面一一对应（例如吸收体/工艺头仍按六面光学求解，但对外只暴露一个逻辑 `optical_in` 适配接口）。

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
- 边缘接口声明：
  - `requires`：`InterfaceRequirement(role, domain, direction, minGrade)`，要求最终构件上存在满足角色/域/方向/等级的接口；
  - `provides`：`InterfaceProvision(role, domain, direction, grade, preferredSide)`，在粗胚的空闲边缘插槽上提供新接口；`preferredSide` 可为空，由编译器按插槽顺序选择；
  - `transfers`：`InterfaceTransfer(id, kind, inputRoles, outputRoles, energyRole, efficiency, function)`，声明跨接口域转换（如 `optical_to_electrical`）的描述符，编译时只绑定角色和保存参数，运行期转换由对应引擎实现。

小原件不保存自己处于哪个粗胚、也不逐 tick 计算内部光学；运行时只看编译结果。

### 2.3 组合与编译 `OpticalAssembly` / `CompiledOpticalPart`

当前核心结构：

```text
OpticalAssembly(blank, placements=[Placement(modifier, x, y)])
  .compile(face, turn) -> CompiledOpticalPart

CompiledOpticalPart(
    OpticalPart part,                    // 静态黑盒/平均响应，直接给现有 OpticalWorld
    List<ResponseModulation> modulations,// 周期函数描述符，可为空
    List<InterfacePort> interfaces,      // 固定端口 + 小原件提供的边缘接口
    List<InterfaceTransfer> transfers,   // 转换描述符，本轮只编译/保存/展示
    OpticalConstruction construction,    // 构造记录，不参与逐 tick 计算
    int compilerVersion                  // 编译器版本
)

OpticalConstruction(
    String blankId,
    List<PlacedModule(modifierId, x, y)>,
    int gridWidth, int gridHeight,
    List<PortBinding(role, socketId, source)>  // source = "blank" 或小原件 id
)
```

构造检查：

- 小原件必须兼容粗胚种类；
- 放置坐标非负，且不超出网格；
- 任意两个小原件的网格矩形不能重叠；
- 构造时对放置列表按 `(y, x, modifierId)` 排序，效果按该顺序依次应用；因此结果确定，但**不是**任意顺序都等价。目录设计应避免多个小原件竞争设置同一参数。
- 边缘接口/转换的解析在构造和编译时检查；详见 2.4。

编译检查：

- 以粗胚为基础，依次应用效果；`OpticalPart` 的最终字段必须合法；
- 只有 `FILTER`、`LENS`、`SENSOR` 可以携带响应调制描述符；
- 若存在调制，要求所有频段的基础响应 ± 幅度之和都落在 `[0,1]`；
- 响应/系数不得出现负值或无源增益。

构造记录保留 `blankId、modifierId、x、y、gridWidth、gridHeight` 及接口绑定 `bindings(role, socketId, source)`；编译结果和构造记录一起保存，运行时不用再遍历小原件。

### 2.4 边缘接口、需求/提供与转换

边缘接口用于把光学构件接到其他引擎或外部网络，但不占用内部网格格子。核心模型分三层：

- **粗胚固定接口** `basePorts`：每个绑定一个 `edgeSockets` 插槽，`source="blank"`，编译后始终存在；
- **小原件提供的接口** `provides`：占用一个当前空闲且兼容的边缘插槽；优先 `preferredSide`，否则按粗胚 `edgeSockets` 顺序取第一个未占用且 `accepts(domain, grade)` 的插槽；每个插槽最多一个接口；
- **小原件需求** `requires`：检查最终接口集合中是否存在同 role 的端口，且域、方向（或双向端口）、最低等级匹配；
- **转换** `transfers`：描述输入/输出/能量 role 的绑定；编译时校验引用的 role 存在、输出不能是 INPUT 方向、输入/能量不能是 OUTPUT 方向、转换 id 唯一；具体运行期转换留给 Phase 3。

`EdgeSocket` 是有限的：粗胚定义几个就最多绑定几个接口，不会因安装小原件而扩展，也不消耗槽位网格。`PortBinding(role, socketId, source)` 记下每个接口最终落在哪个插槽、来自粗胚还是哪个小原件，写入构造记录，供预览、蓝图和迁移使用。

接口域 `InterfaceDomain` 包含 OPTICAL、ELECTRICAL、MECHANICAL、POWER、THERMAL、SIGNAL；方向为 INPUT/OUTPUT/BIDIRECTIONAL；接口和插槽都有正等级 `grade`。当前光学求解器只消费 OPTICAL 域，其他域在 Phase 3 由对应适配器/转换实现。

**能量与有源转换规则**：

- 被动光学小原件仍只能降低/重分配透射与反射，不能产生无源增益；
- 有源转换（例如 `photoelectric_core` 的 `optical_to_electrical`）必须在转换描述符中声明 `energyRole`，且该能量接口必须绑定到可接受对应域的边缘插槽；没有能量端口或没有外部能量供给时，运行期转换输出为 0（或该转换不可用），不能凭空产生能量；
- `efficiency` 必须在 `(0,1]`；转换输出受 `efficiency × 输入` 和能量端口供给量共同约束，差额计为损耗/热，不得大于输入，不得形成免费增益；
- 转换描述符 `function` 例如 `linear_threshold`：低于阈值不输出、高于阈值后线性响应；精确阈值和曲线参数由 Phase 3 的转换实现定义，本里程碑只编译、保存和展示描述符；
- 在 Phase 3 接入前，`CompiledOpticalPart.part` 仍按静态光学性质参与现有 `OpticalWorld` 求解；`transfers` 不产生电/功率输出，也不从光路中额外扣能。Phase 3 实现转换时必须把被转换的光功率/能量计入光学与能量账，避免重复计算。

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

| ID | 编译类型 / 端口 | 网格 | 固定端口（已占插槽） | 空闲边缘插槽 | 基础性质 | 允许的小原件 |
| --- | --- | --- | --- | --- | --- | --- |
| `lens_blank` | `LENS`，1 入 1 出同轴 | 4×4 | W0 `optical_in`、E0 `optical_out` | 无 | 焦距 1.0 m，逐频段透射 0.90 | `uv_cut*`、`ir_cut*`、`anti_reflection`、`focus_*`、`cosine_modulator` |
| `filter_blank` | `FILTER`，1 入 1 出同轴 | 3×3 | W0 `optical_in`、E0 `optical_out` | 无 | 逐频段透射 0.90 | `uv_cut*`、`ir_cut*`、`anti_reflection`、`cosine_modulator` |
| `mirror_blank` | `MIRROR`，主面/转向面 | 3×3 | W0 `optical_a`、E0 `optical_b`（双向） | 无 | 反射率 0（未镀膜） | `mirror_coating` |
| `splitter_blank` | `SPLITTER`，入口/直通/转向 | 4×4 | W0 `optical_a`、E0 `optical_b`、N0 `optical_c`（双向） | 无 | 反射率 0（未镀膜） | `splitter_quarter`、`splitter_half` |
| `sensor_blank` | `SENSOR`，1 入 1 出同轴 | 3×3 | W0 `optical_in`、E0 `optical_out` | N0：POWER/ELECTRICAL；S0：ELECTRICAL/POWER/SIGNAL | 耦合 0.05（全频段），采样周期 10 刻 | `sensor_high`、`sensor_fast`、`photoelectric_core` |
| `absorber_blank` | `ABSORBER`，六面吸收 | 3×3 | W0 `optical_in` | 无 | 热容 1000 J/K | `thermal_mass` |
| `processor_blank` | `PROCESSOR`，六面吸收 | 4×4 | W0 `optical_in` | 无 | `cut-thin`（20 W / 5 J） | `capacity_medium`、`capacity_heavy` |
| `source_blank` | `SOURCE`，单出射面，光束半宽 0.05 m | 3×3 | E0 `optical_out` | 无 | 可见光 100 W | `uv_emitter` |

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
| `photoelectric_core` | 2×2 | 传感器 | 无静态光学效果；需要 `optical_in`，提供 `power_in`（N 侧）与 `electrical_out`（S 侧），并声明 `optical_to_electrical` 转换（见 4.3） |

说明：当前目录没有硬编码“同一小原件最多 N 个”或互斥组；同属性多个效果按排序后的放置顺序应用，`Set*` 后应用者覆盖前者。后续若增加唯一/互斥/最大数量约束，应同步更新目录和测试。

### 4.3 边缘接口小原件：`photoelectric_core`

`photoelectric_core` 是第一个跨接口域小原件，演示“需求/提供/转换”模型：

```text
放置：2×2 网格（传感器粗胚 3×3）
requires:
  optical_in   OPTICAL   INPUT   grade 1
provides:
  power_in     POWER     INPUT   grade 1   preferredSide = NORTH
  electrical_out ELECTRICAL OUTPUT grade 1 preferredSide = SOUTH
transfer:
  id = photoelectric
  kind = optical_to_electrical
  inputRoles = [optical_in]
  outputRoles = [electrical_out]
  energyRole = power_in
  efficiency = 0.7
  function = linear_threshold
```

在 `sensor_blank` 上编译的结果：

```text
interfaces:
  optical_in   (W0, OPTICAL, INPUT,  grade 1, source=blank)
  optical_out  (E0, OPTICAL, OUTPUT, grade 1, source=blank)
  power_in     (N0, POWER, INPUT, grade 1, source=photoelectric_core)
  electrical_out (S0, ELECTRICAL, OUTPUT, grade 1, source=photoelectric_core)
bindings:
  optical_in → W0 / blank
  optical_out → E0 / blank
  power_in → N0 / photoelectric_core
  electrical_out → S0 / photoelectric_core
transfers: [photoelectric]
```

`N0` 接受 POWER/ELECTRICAL，`S0` 接受 ELECTRICAL/POWER/SIGNAL；`photoelectric_core` 的两个 provision 分别匹配对应侧与接口域，不占用内部 3×3 网格。`sensor_blank` 的固定 `optical_in`/`optical_out` 仍由光学端使用；`photoelectric_core` 不改变 `OpticalPart` 的静态耦合/透射字段，运行时把光输入转换为电输出由 Phase 3 的转换实现。

**能量规则**：`optical_to_electrical` 是有源转换，必须有 `power_in` 能量端口（对外由构件边缘的 N0 接口接入外部 POWER/机械功率），且 `efficiency=0.7` 限制输出不超过输入光功率的 70%；输出还受能量端口可供给量约束，差额计为损耗/热。没有接通能量端口或能量不足时转换输出为 0，不能把 `photoelectric_core` 当作无源增益或免费电源。`linear_threshold` 的阈值与线性段参数属于 Phase 3 转换实现，本里程碑只编译/保存/展示描述符。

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
- **边缘接口（本轮）**：`interfaces`、`transfers`、`bindings` 只参与编译校验、构造记录、保存和 UI 展示；`OpticalWorld` 本轮仍只使用 `part`，不执行任何跨接口域转换，也不会因 `photoelectric_core` 扣减或增加光功率。光路/能量守恒在 Phase 3 实现转换时再接入，并且必须把被转换的光功率计入同一套能量账。
- **Phase 3 周期被动调制**：每个受影响构件在 tick 时求值 `responseAt(tick)`，更新其逐频段响应后重解；相位/计时器写入存档。必须满足：
  - 每个频段 `0 ≤ response ≤ 1`；
  - 吸收/损耗取 `remaining`，功率守恒；
  - 不允许负吸收、无源增益或把调制烘焙成永久增益；
  - 动态网络规模/重解频率有上限，必要时限制同一网络的动态构件数。
- **信号/控制**：传感器测到的光强可以驱动控制信号（红石、机械制动/阀门等），这是独立于光功率守恒的信号层；**光强不能无代价地放大成光功率**。主动光输出必须声明外部泵浦/机械功率来源，明确排除在“被动组装”之外。
- **有源转换**：`photoelectric_core` 的 `optical_to_electrical` 在 Phase 3 由转换运行期实现；要求 `power_in` 端口存在并接通外部功率，输出满足 `efficiency=0.7` 和 `linear_threshold`，不足/无能量时输出 0，多余能量作为损耗/热处理，不得产生免费增益。编译期已经校验输入/输出/能量 role 的存在和方向。
- 周期函数只用目录内置的参数化描述符，不支持玩家任意公式；这样可测试、可存档、可平衡。
- 周期至少为 2 刻；`periodTicks == 1` 会退化成常数偏移，和“baseline 为平均响应”的约定矛盾，因此由核心拒绝。

### 6.4 装配台与构件视图的边缘显示

- 装配台在网格四周显示粗胚的**固定端口**和**空闲边缘插槽**：插槽 id、所在边（N/E/S/W）、沿边偏移、可接受接口域、等级、是否被占用；

- 小原件通过**可搜索目录浮层**选择，不再前后翻页：支持名称/ID/接口/转换搜索、类别页签（全部/光学/转换/电气/机械/能量/热/信号/最近）、默认“仅适用当前粗胚”过滤、滚轮与滚动条、键盘上下与 Enter；不兼容项可关闭过滤查看但不可选。粗胚数量少时保留 `◀▶` 切换；选择以服务端目录索引提交并由菜单校验。
- 放入/取下小原件时，实时显示每个 `provides` 将占用哪个插槽、`requires` 是否满足、`transfers` 引用的接口是否存在；冲突（插槽已占用、域/等级/方向不匹配、无可用插槽、转换引用缺失）在编译前直接给出具体原因；
- 编译预览除光学性质外，还列出最终 `interfaces`、`transfers` 和 `bindings`（role → socketId / source），构造记录展示同样的绑定；编译后的构件物品/构件视图只读展示这些描述符，便于确认 N0/S0 等边缘接口和转换配置；
- 本轮只做“编译/保存/展示”边缘描述符，不在 UI 显示实时电功率/转换输出；这些实时读数在 Phase 3 转换运行期加入。

## 7. 存档、蓝图与迁移

- 新快照同时保存 `construction`（粗胚 ID、网格尺寸、小原件 ID/x/y、接口 `bindings`）和编译结果（`part`、`modulations`、`interfaces`、`transfers`、`compilerVersion`）。
- `OpticalAssemblyIO` 当前格式版本为 2，已保存 `interfaces`、`transfers` 和构造记录里的 `bindings`；格式版本 1 的旧快照仍可读取（无边缘接口时按空集合恢复）。读取时校验字段、接口/转换引用和调制范围，不查询当前目录，因此旧编译结果可以在规则改变后继续使用。不在目录里的构造记录仍可读取用于展示/迁移，重新编译时才按当前目录校验。当前 `OpticalAssemblies.COMPILER_VERSION` 为 2（包含边缘接口模型）。
- 旧版本存档（没有 assembly 记录）照常加载：其中的普通 `OpticalPart` 视为**已编译的 legacy 构件**，不因缺少粗胚/小原件而失效；UI 可标记“无构造记录/仅性质”。
- 读取时若 `compilerVersion` 与当前规则一致，直接使用已存编译性质/接口描述符；若规则版本变化，**默认保留旧编译结果**（保证存档行为不变），只有玩家显式点击“重新编译”才按新规则重算并显示差异，不自动改变旧机器性能。接口绑定变化同样属于重新编译差异，不静默覆盖已编译快照。
- 蓝图只导出 `construction`（可加粗胚/小原件清单），不携带热量、剂量、采样保持值、相位等运行状态；导入后重新编译，并明确提示编译器版本/性质差异。
- 构造记录用于 UI 展示、拆解返还和教程；运行时性能只取决于编译后的黑盒，不随小原件层数增长而逐 tick 变慢（动态描述符除外）。

## 8. 范围边界

本里程碑明确**不做**：

- 不在每个 tick 模拟粗胚内部各层小原件的传播；编译后只看黑盒性质。
- 不支持小原件旋转、任意端口几何、任意空间图案/扫描/脉冲/相干光学；端口沿用现有 `OpticalPart` 拓扑。
- 不支持任意扩展边缘插槽、任意动态端口布局或小原件新增边缘插槽；每个粗胚的 `edgeSockets` 数量固定，插槽不占网格，固定端口和 provision 都必须绑定到已有插槽。
- 不做无源增益、负吸收、免费光源或玩家任意函数；只有目录中的被动描述符与有源转换描述符。有源转换（`optical_to_electrical` 等）必须声明并接通能量端口，当前里程碑只编译/保存/展示描述符，运行期转换在 Phase 3 实现。
- 不把 Phase 3 周期调制塞进 Phase 1/2 的静态 `OpticalPart`；Phase 1/2 只存储描述符。
- 不在 Phase 2/2.5 做生存配方平衡/完整经济链；Minecraft 垂直切片先是创造模式可用的粗胚、小原件、装配台、编译和放置。
- 本轮不在运行时执行电/功率/信号转换，也不在 UI 显示实时转换读数；只做到编译校验、构造绑定、快照保存、描述符展示。
- 不做完整测试台认证、蓝图 UI 和旧规则自动迁移；分别在 Phase 4 完成。

## 9. 分阶段实施与任务分配

### Phase 1：核心模型与测试（`task-1`，核心开发）——已完成

- 实现 `industry.optics.assembly`：`OpticalBlank`、`OpticalModifier`、占格/兼容校验，`OpticalAssembly` 编译、`CompiledOpticalPart`、`ResponseModulation`、`OpticalConstruction`、编译器版本、目录。
- 静态编译输出现有 `OpticalPart`；保留周期描述符，并提供 `responseAt(tick)`；不改变现有静态求解。
- 新增 `OpticalAssemblyRegression` 并接入 `build.sh`；覆盖目录、网格重叠/越界、种类不匹配、粗/精占地、UV+IR 滤光、余弦描述符、响应范围、构造记录、编译器版本；保持现有 40+17 项通过。

### Phase 2：Minecraft 装配台垂直切片（`task-3`，需 Phase 1）——已完成垂直切片

- 创造模式物品：八种粗胚、小原件；装配台菜单/屏幕：网格预览、可放/不可放提示、编译预览、取出编译构件。
- 放置编译构件入 `OpticalData`/`OpticalWorld`；存档保存构造记录 + 编译快照；旧普通光学方块不变。
- 只做垂直切片：不做平衡配方、自动装配、蓝图；共享文件修改先与 Lead 对齐。
- 已完成：创造模式粗胚/小原件物品、装配台菜单/屏幕、编译构件物品与方块、构造/快照持久化、按朝向重编译与旧快照回退、光路/护目镜/断点接入、资源与语言。

### Phase 2.5：边缘接口模型（本轮，进行中）

- 核心模型：粗胚固定端口 `basePorts` + 有限空闲 `edgeSockets`（`EdgeSide`/`offset`/`accepts`/`grade`）；小原件 `requires`/`provides`/`transfers`；`InterfacePort`/`InterfaceRequirement`/`InterfaceProvision`/`InterfaceTransfer`；构造记录增加 `bindings(role, socketId, source)`；`CompiledOpticalPart` 增加 `interfaces` 与 `transfers`。
- 目录：`sensor_blank` 固定 W0 `optical_in`、E0 `optical_out`，空闲 N0（POWER/ELECTRICAL）与 S0（ELECTRICAL/POWER/SIGNAL）；新增 `photoelectric_core`（2×2，SENSOR；要求 `optical_in`，提供 N 侧 `power_in` 与 S 侧 `electrical_out`，转换 `optical_to_electrical`，能量端口 `power_in`，效率 0.7，函数 `linear_threshold`）；其他粗胚使用匹配的固定光学端口，当前没有额外空闲插槽。
- 本轮完成/进行中：编译解析/校验/绑定；构造记录与编译结果保存 `interfaces`/`transfers`/`bindings`；`OpticalAssemblyIO` 格式版本 2 保存边缘接口与绑定并兼容版本 1 读取；装配台显示边缘插槽（base/bound/free）、需求/提供、绑定和转换描述符，构件物品/视图读取相同描述符；测试覆盖需求/提供/冲突/能量端口/序列化；运行时仍只使用静态 `part`。

### Phase 3：运行时周期调制、信号/控制与有源转换（新任务，需 Phase 1/2.5）

- 调度前置骨架已落地（见下）：`OpticalData` 不再每刻扫描全部构件，`OpticalWorld` 只按需积分热量/剂量、按到期表采样传感器，纯静态网络只在结构/功率变化后求解一次；后续周期调制按分段采样到期重解，不逐刻全量重解。
- 扩展运行时按采样周期评估 `ResponseModulation`（先 cosine，可加 step），保存相位/计时器；到期分段重解并核对能量守恒；热量/剂量/传感器按实际间隔积分，不因采样变慢而丢失能量账。
- 传感器读数接信号输出（红石/比较器或机械控制口），光强→控制信号；光功率主动增益另行设计，不在本阶段偷偷实现。
- 实现 `photoelectric_core` 的 `optical_to_electrical` 运行期转换：必须接通 `power_in` 能量端口，按 `efficiency=0.7`、`linear_threshold` 约束输出；无能量/无输入时输出 0，被转换光功率和损耗计入能量账，不能免费增益或重复计费。

### Phase 4：蓝图、标准化与旧存档迁移（新任务，需 Phase 2）

- 构造记录导入/导出蓝图、重新编译差异、测试台验收/光学标准件、旧 `compilerVersion` 的显式迁移 UI；不自动覆盖旧编译结果。
