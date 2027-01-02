# PRINCIPIA 协作规范

一个分支解决一个问题，一个提交说明一个可以独立复核的变化。本文约定从新提交起使用，不改写历史。开发优先级与学科分工见 [PLAN](PLAN.md)，构建入口见 [README](README.md)。

## 分支与合并

- `develop` 是日常集成分支，功能、修复和文档 PR 默认都指向它。不直接在 `develop` 或 `main` 上开发。
- `main` 以分科开发前的共同基线（`e85ae97`）起步。此后仅在重大更新验收通过后，通过 `develop` → `main` 的 PR 同步。日常功能、修复和预览包不单独同步到 `main`。
- 分支名用小写英文和短横线：`feature/optical-tachometer`、`fix/belt-refund`、`docs/contributing`、`refactor/observation-api`。确实依赖未合并分支时，在 PR 写明依赖与基线，先合前置再复核差异。
- 不强推共享分支，不重写他人提交，不移动已发布标签。共享分支回退用 `git revert`，涉及存档时先确认降级是否可读。

```sh
git status --short                  # 确认工作区；先妥善保存未完成的改动
git fetch origin
git switch -c feature/optical-tachometer origin/develop
# 修改、测试后按文件或按块暂存；新文件用 git add <路径>
git add -p
git diff --cached --check
git diff --cached
git commit -m "feat(precision): 按半开时间窗统计通光上升沿"
git push -u origin HEAD
```

## 提交信息

格式：`类型(范围): 动作和结果`。用半角标点，冒号后空一格，中文或英文均可。范围用最具体的模块名，如 `api`、`runtime`、`mechanics`、`optics`、`precision`、`foundation`、`mods`、`repo`。跨模块改动选主要范围，在正文交代其余影响。

| 类型 | 用途 | 示例 |
| --- | --- | --- |
| `feat` | 新能力 | `feat(optics): 增加光路断点读数` |
| `fix` | 修复错误 | `fix(mechanics): 拆带时只退回一次钢坯` |
| `refactor` | 保持行为的重构 | `refactor(foundation): 分离护目镜采样接口` |
| `test` / `perf` | 回归或性能优化 | `test(precision): 覆盖窗口边界读档` |
| `build` / `ci` | 构建、依赖或自动检查 | `build(mods): 分别编译机械与光学适配器` |
| `docs` / `chore` | 文档或维护 | `docs(repo): 补充联调验收步骤` |

修复与对应回归放在一起；不要混入无关格式化、生成物或别人的工作。复杂改动在正文写原因、方案和验证结果。不兼容改动用 `!`，如 `feat(api)!: 修改角度端口单位`，并在页脚写 `BREAKING CHANGE: ...`，说明旧版行为、影响、迁移和回退办法。不能只写“更新”“修 bug”或版本号。

## 目录与接口

- `engine/api` 定义公共量和协议；`engine/runtime` 负责调度。各求解器只依赖公共 API，不引用 Minecraft 或另一学科。组合设备放 `integrations/`，游戏注册、渲染和世界采样放 `mods/`。测试代码不进发布包。
- 公共接口先给一组输入、输出和失败样例，注明单位、方向、时间边界、缺信号与重启语义。双方确认后由一人改共享入口，另一人复核。不要在两个求解器重复结算同一份物料或能量。
- Java 引擎目标 17，游戏端 JDK 21。沿用附近代码风格，UTF-8、换行按 `.gitattributes`。注册 ID、网络字段、存档键和枚举持久化顺序视为兼容接口，不能随类名重构顺手改掉。
- 不提交本地路径配置、密钥、游戏目录、世界、日志、缓存和构建产物。资源生成器与受影响的受控资源一起提交；新素材注明来源和许可。试验存档只操作副本。

## 提交前验证

从仓库根目录执行，PowerShell 将 `./gradlew` 换成 `./gradlew.bat`。按改动叠加检查，在 PR 写实际运行的命令和结果，未测项说明原因，不能用编译成功代替运行验收。

| 改动 | 最低检查 |
| --- | --- |
| 仅文档 | 复核路径、链接、命令和 `git diff --cached --check` |
| 单科引擎 | `./gradlew :engine:mechanics:check` 或 `./gradlew :engine:optics:check`，附可复现的边界用例 |
| 公共接口、联调或构建 | `./gradlew check` 和 `java engine/Build.java test`，核对反序注册、回放与恢复 |
| NeoForge 或资源 | `./gradlew -Pgame :mods:build`，按影响验证客户端、独立服、GameTest 与资源；可选包分别测试在场和缺席 |
| 存档、网络或性能 | 旧档副本升级并重开，核对物料、轴相位和光学状态；网络测重连，性能给出同场景前后数据与环境 |

## PR 与发布

PR 标题沿用提交格式，按[模板](.github/pull_request_template.md)填写。请另一位开发者复核共享接口、跨科行为和迁移。合并前检查目标分支、实际差异、测试及未解决意见；零碎修订可 squash，独立可回退的提交保留。合并后再清理已合并分支。

`engine-m2.7` 一类标签标记引擎验收点，不代表游戏已发布。游戏试玩用 `v0.1.0-alpha.22.1` 一类标签，发布前核对模组元数据、Jar 文件名、[更新日志](CHANGELOG.md)、安装组合和验收提交；在通过验收的提交上创建带说明的标签，只推送本次明确发布的标签。未发布的计划不写成已交付功能。
