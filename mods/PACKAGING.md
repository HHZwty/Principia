# M2.8 · 三包安装与验收（alpha.23 开发版）

**只用新建测试世界。** 不与 alpha.22.1、离线合包或其他版本混装。双端安装相同版本和组合。旧档迁移和缺包写回保护属于 M2.9；不要在已有世界中途移除学科包。

## 构建

仓库根目录，JDK 21；资源检查用 Python 3.11 以上，无第三方依赖。Windows 可用 `./gradlew.bat`。

```sh
./gradlew -Pgame :mods:build
python mods/tools/check_split.py
```

只取 `mods/build/libs/` 中下列文件，后缀均为 `-0.1.0-alpha.23+mc1.21.1.jar`。目录可能留有更早版本。`mods/build-local.ps1` 生成的是单文件对照合包，不能拿来验证可选安装。

| 文件前缀 | Mod ID | 内容 |
| --- | --- | --- |
| `principia-foundation` | `principia` | 必装。公共内核、调度器、创造栏、扳手、护目镜和五种插槽模块 |
| `principia-mechanics` | `principia_mechanics` | 只依赖同版底座与游戏环境。传动、加工、仪表和机械求解器 |
| `principia-optics` | `principia_optics` | 只依赖同版底座与游戏环境。光学构件、断点器和光学求解器 |

三个入口共用原有 `principia:*` 注册 ID。机械和光学各自实现 `Wrench.Target`、`Observation.Target`，底座不加载学科类。护目镜插槽编号保持不变，未安装的学科不产生相应读数。资源生成器仍使用同一个源目录；构建按文件名分发资源并拆分语言键，公共色板归底座。新增模型后检查各包单独安装时的引用。M2.7 精密工程库尚未接入游戏，不要把引擎 Jar 放进 mods。

## 验收记录

Minecraft 1.21.1，Java 21，Gradle 编译使用 NeoForge 21.1.252，独立服使用 21.1.228。每种组合用独立目录，正常启动后将对应物品装箱，执行 `stop`，重新启动并读取箱子。另在隔离 GameTest 服安装测试模组，开启 `-Dneoforge.gameTestServer=true`，用 `-Dprincipia.test.profile=下表值` 选择用例。测试模组不随玩家包分发。

| 组合 | profile | 独立服重开后读到 | GameTest |
| --- | --- | --- | --- |
| 底座 | `foundation` | 扳手 | 1/1，注册隔离、护目镜装卸与佩戴 |
| 底座、机械 | `mechanics` | 扳手、轴 | 2/2，含第一块钢板 |
| 底座、光学 | `optics` | 扳手、光源 | 2/2，含光源遥测与仪表隔离 |
| 三包 | `all`（默认） | 扳手、轴、光源 | 14/14，含轧制、传动、联锁、光学遥测 |

单放机械或光学包均被加载器拒绝，日志包含 `requires principia 0.1.0-alpha.23`。静态检查覆盖包依赖、类包冲突、155 个非语言资源和两份语言文件。普通服超平坦测试未指定地层，出现 `No key layers` 配置日志，随后正常建档；重测应指定完整地层或使用默认世界。

**尚未完成：** 四种组合分别用真实客户端启动、建档、重开，核对创造栏、模型、菜单、扳手与 HUD；机械单装实际轧板、光学单装搭建光源到探头的光路，停服前后对照设备状态。装箱检查只验证物品 ID，不代表设备存档或旧档迁移已通过。
