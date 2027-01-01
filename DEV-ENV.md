# 开发环境（Linux 工作区）

本文件记录 `Principia-milestone-m2-neoforge` 在当前 Linux 工作区已配置好、可直接复用的环境。
原项目的构建说明面向 Windows（`build.ps1` / `build-local.ps1`），这里给出 Linux 下等价的路径与命令。

## 已确认可用的组件

| 组件 | 位置 / 版本 | 用途 |
| --- | --- | --- |
| JDK 21 | `/home/peak/code/minecraft/java21/current`（Microsoft OpenJDK 21.0.12.1） | 游戏侧编译运行；内核用 `--release 17` 保持 Java 17 兼容 |
| Gradle | 本目录 `minecraft/gradlew`，Gradle 9.2.1（复用 `~/.gradle` 缓存） | 构建 NeoForge 模组 |
| ModDevGradle | 2.0.147（本地缓存） | Gradle 模组插件 |
| NeoForge | **21.1.252**（本地缓存） | Minecraft 1.21.1 模组开发 |
| Python | `python3` 3.12 + Pillow 10.2.0；科学检查用工作区 `.venv`（numpy/scipy/scikit-image） | `minecraft/tools/assets.py`、资源检查 |

`JAVA_HOME` 已写入 `~/.bashrc`（指向 `java21/current`），新开终端即可直接使用 `java` / `javac`。

## 与文档版本的差异

项目文档与 `neoforge.mods.toml` 依赖范围写的是 NeoForge **21.1.228**，但本机 `maven.neoforged.net` 当前不可达，
`~/.gradle` 中只有 21.1.252 的缓存。因此 `minecraft/build.gradle` 临时改为：

- 插件 `net.neoforged.moddev`：`2.0.152` → `2.0.147`
- `neoForge.version`：`21.1.228` → `21.1.252`

模组描述文件中的依赖范围 `[21.1.228,21.2)` 可兼容 21.1.252，未改动。网络恢复后若要严格对齐原版，
把 `minecraft/build.gradle` 的两处版本改回即可（`21.1.228` / `2.0.152`）。

## 构建命令

内核（仓库根目录，等价于 `./build.ps1`，Linux 下改用新增的 `build.sh`）：

```bash
export JAVA_HOME=/home/peak/code/minecraft/java21/current
./build.sh test     # 独立内核全部回归（27 项 + 端口/产品/生命周期/存档）
./build.sh build    # 生成 build/principia-core.jar
./build.sh replay   # 生成 build/rolling.csv 与 build/stall.csv
./build.sh bench    # 生成 build/baseline.csv
./build.sh all      # 测试 + 回放 + 基准
```

模组（`minecraft/` 目录，Gradle / ModDevGradle 路径，已离线验证可编译打包）：

```bash
cd minecraft
export JAVA_HOME=/home/peak/code/minecraft/java21/current
./gradlew --offline build          # 生成 build/libs/principia-0.1.0-alpha.20.1+mc1.21.1.jar
./gradlew --offline compileJava    # 仅编译
```

构建产物：`minecraft/build/libs/principia-0.1.0-alpha.20.1+mc1.21.1.jar`（放入游戏 `mods`）。

说明：

- Gradle 需要写入 `~/.gradle` 缓存；在本工作区沙箱中需放宽文件权限才能运行。
- `./minecraft/build-local.ps1` 依赖 Windows 上已安装的客户端/服务端库（`D:\mc\libraries`、`D:\1.21.1\libraries`），
  本机没有这些目录，改用上述 Gradle 路径；`minecraft/src/gametest` 的独立 GameTest 模组不参与普通构建。
- 资源生成仍用 `python3 minecraft/tools/assets.py`，只依赖 Pillow，已可用。
