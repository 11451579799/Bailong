# 白龙 3.1.1 开发索引

在 `Bailong/Boss` 下运行命令。安装、配置、构建和发布见 [README](README.md)。Java 包以 `dev.jixue` 为根，通用入口是 `src/main/java/dev/jixue/Jixue.java`，客户端入口是 `src/client/java/dev/jixue/client/JixueClient.java`。JUnit 用例在 `src/test/java`，实机驱动在 `src/preview/java`。

## 按改动定位

| 任务 | 包与入口 | 相关测试 |
| --- | --- | --- |
| 四幕流程、14% 结界与首轮冲锋 | `combat` 的 `Battle`、`Battle.Move`（招式 ID、时序与预警）、`CombatDirector`、`AttackCycle`、`CombatMechanics`，`entity` 的 `WhiteDragon`（实体与决策）、`DragonRite`（入场与阶段转换）、`AttackExecutor`（逐刻调度、前摇、命中和中断）、`DragonSteering`、`DragonManeuvers`、`FrostDome`、`StormEye` | `BattleTest`、`DirectorTest`、`AttackTest`、`CombatMechanicsTest` |
| 部位伤害、破势与掉落 | `entity` 的 `DragonDamage`、`StrikeResolution`、`DragonLoot`、`DragonRemains`，`combat/StrikeZone` | `AttackTest`、`LandingTest` |
| 配置与地形保护 | `config/BossConfig`、`entity/DragonTerrain`、`world/RuinCourt` | `BossConfigTest`、`TerrainTest` |
| 飞行、骨骼、碰撞与登背 | `flight` 的 `Flight`、`FlightSolver`（整刻采样夹具见测试 FlightTrial）、`FlightContacts`、`FlightCollider`、`BodyFlow`、`PursuitPath`、`MotionTrack`、`RenderPose`，`entity` 的 `DragonPart`、`SpineRiding`、`CourtLanding` | `FlightTest`、`MotionStorageTest`、`LandingTest` |
| 战斗同步与提示 | `network` 的 `CombatFrame`、`CombatSync`、`RideSignal`、`StormSignal`，`combat/Presentation`、`client/BossHud`、`client/CameraImpulse` | `CombatSyncTest`、`PresentationTest` |
| 预警、风暴与冰场 | `combat` 的 `Telegraph`、`FrostPattern`、`StormBanks`，`client` 的 `BossAtmosphere`、`StormHorizon`、`StormClouds`、`FrostArt`、`FrostGeometry`、`VoxelDraw` | `FrostPatternTest`、`SpectacleTest` |
| 竹海遗坛、遗址与石门 | `world` 的 `SanctumStructure`、`CloudseaSanctum`、`BambooGrove`、`RuinLayout`、`RuinCourt`、`FrostPass`、`WindEye`，`entity/FrostSentinel` | `RuinLayoutTest`、`SentinelTest` |
| 寻坛、锻造、护符、神器与联动 | `content` 的 `AstrolabeItem`、`ModItems`、`Charms`、`CloudCleaverItem`、`MirrorAegisItem`、`SkyPearlItem`、`Setsu`，`mixin/GalePlumeMixin` | `wave3.txt`、`grove.txt` |
| 模型、配色、光影与批处理 | `client` 的 `DragonRig`、`DragonRenderer`、`DragonVertices`、`DragonPalette`、`IrisCompat`、`EffectBatch`、`JixueRenderers`，`mixin` 的 `DragonRigMixin`、`RigLayerMixin`、`RigTransformAccessor`、`EffectBatchMixin` | `RenderingTest`、`ClientResourcesTest`、`effects.txt` |
| 配乐、音效与唱片 | `client/BossMusic`、`combat/ScoreMix`、`content/BossSounds`、`entity/DragonVoice` | `wave2.txt` |

## 资源与验证

- `src/main/resources` 存放 NeoForge 元数据（`META-INF/neoforge.mods.toml`）、Mixin 配置、`assets/jixue` 下的语言、音效和贴图，以及 `data` 下的配方、标签与世界生成数据。
- `build.gradle` 调用 `art/src/bake.py` 分别烘焙配色、动作和精灵图。配色见 `dragon_colors.py` 与 `materials/`，动作轨道用 TRK3（二阶差分、ZigZag、字节分平面），兼容读取 TRK2。编码见 `flight_storage.py` 与 `sentinel.py`，物品与环境见 `sprites.py`、`ruins.py` 和 `storm.py`，均在 `art/src/` 下。
- 镇龙石傀源稿为 `art/Sentinel.blend`。烘焙读取 `art/work/frost_sentinel.bbmodel`，核对 `assets/jixue/textures/entity/frost_sentinel.png`（128×128），输出 `dev/jixue/sentinel.bin`。`SentinelTest` 覆盖五套动画。
- `python -B tools/dev.py` 调用 `verifyMod`，按 Gradle 输入增量执行。`python -B tools/dev.py full` 强制重跑，依赖已缓存时可加 `--offline`。`tools/check_jar.py` 无损重打包并逐条核对内容，检查入口、资源引用与配色包。预览和发布使用根目录验证通过的 JAR。失败时先看控制台，Gradle 加 `-PverboseTests` 显示测试标准输出。JUnit 报告在 `build/reports/tests/test/index.html`。
- 服务器碰撞计时在独立 JVM 中运行（`serverFlightTest`），随 `test` 自动执行。只查飞行用 `.\gradlew.bat test --tests '*FlightTest'`，替换类名可选其他 JUnit 用例。只查美术脚本用 `python -B -m unittest discover -s test -p "test_*.py" -v`。仅修改文档用 `python -B tools/dev.py docs`。
- 使用 JDK 25 运行 `.\gradlew.bat runGameTestServer`，在 `build/gametest` 下启动独立的 NeoForge 测试服务端。`ServerTrial` 检查指令、祭坛、白龙生成与更新，并验证 16 个受击部位的攻击编号、独立更新计数和退场清理。测试驱动只打进 `studio.jar`。

## 隔离预览

`tools/preview.py` 先验证构建，将模组和 `build/studio/studio.jar` 复制到隔离目录的 `fixture`，再通过 ModDevGradle 的 `runClient` 加载。测试代码会读取包内状态，因此 FML 用 `MOD_CLASSES` 将两个 JAR 组合为同一 Java 模块。`mods` 仅放额外的光影等依赖。默认目录为 `build/preview-neo`，光影与超分辨率分别使用 `build/preview-neo-iris` 和 `build/preview-neo-sr`。仅光影预览需要本机 NeoForge 实例及匹配的 Iris 和 Sodium。用 `MC_HOME` 指定 `.minecraft`，用 `MC_VERSION_DIR` 指定 `versions` 下的实例目录名。`--shader` 接受光影 ZIP 文件名或包含 `shaders/` 的文件夹名。

不传计划时运行默认截图场景。`--fresh` 新建隔离世界，`--crop x y w h` 指定截图区域。可在一次启动中合并兼容的计划。

```powershell
python -B tools/preview.py --fresh tools/preview/wave2.txt tools/preview/wave3.txt
```

### 战斗计时与动作回放

按目的选择一条命令。以下示例分别测量开启光影时的祭坛战斗、录制野外战斗并采集骨骼轨迹。

```powershell
python -B tools/preview.py --fresh --timing-only --profile --shader "ComplementaryReimagined_r5.10.1.zip" tools/preview/duel.txt
python -B tools/preview.py --fresh --body-trace tools/preview/field.txt
```

- **帧时间**　`DUEL` 和 `ASCENT` 支持 `--timing-only` 跳过视频录制。测性能时关闭 `--body-trace`。只需帧时间可省略 `--profile`，定位长帧时再用它保存 JFR。
- **战斗数据**　`DUEL` 计时输出的 `*-timing.csv` 中，用非空的 `frame_ns` 换算毫秒并计算 P99.5，单独统计 `server_ns`。预览包在同一帧间隔内累加 `GpuSurface.present()` 调用耗时为 `present_ns`，它已包含在 `frame_ns` 中。相减只代表呈现调用之外的耗时，不能直接当成模组耗时。按 `tick` 对照 `*-motion.csv` 中的招式与位置。比较两个版本时保持光影、分辨率、视距和采样窗口一致，单列最大帧时间及超过目标预算的帧数。
- **1% low**　将帧时间从长到短排序，取最慢的 1% 帧（帧数向上取整），用 1000 除以这些帧的平均毫秒数得到 FPS。
- **动作回放**　`Studio` 分派计划，`Duel`、`DuelTrace` 和 `BodyTrace` 负责战斗跟拍与采样。需要区分渲染路径时，可向预览 JVM 传入 `-Djixue.disableGpuRig=true` 或 `-Djixue.disableFaceCulling=true`，每次只改变一项。
- **验收**　检查隔离目录的 `preview.log`。确认出现 `JIXUE_PREVIEW_PASS`，光影测试还要确认 `Using shaderpack` 与指定包一致。另行查看目标画面，计时文件生成后仍可能有战后检查失败。

### 场景索引

计划文件位于 `tools/preview/`。

| 计划 | 用途 | 选项与依赖 |
| --- | --- | --- |
| `palette.txt` | 固定机位核对碧霄、月白、资源重载后保留月白及恢复自动配色 | `--fresh`，可选 `--shader` |
| `effects.txt` | 光影下的透明度、遮挡、特效计时与龙身深度对照 | 可选 `--shader` |
| `pressure.txt` | 第二幕持续绕行与截击 | `--fresh` |
| `wave2.txt` | 四态配乐、唱片让位、远离静音、预警与风暴远景 | `--fresh` |
| `wave3.txt` | 石门、风眼、变形清珠、祝福与结界 | `--fresh` |
| `sentinel.txt` | 镇龙石傀正面、斜侧与重砸 | `--fresh` |
| `ice.txt` | 霜息与冰霰 VFX | `--fresh`、FFmpeg |
| `bloom.txt` | STAR 与 PETAL 表现 | `--fresh`、FFmpeg |
| `scale.txt` | 双形态体型对比、16 部位与第三幕断链与倒塔 | `--fresh`、FFmpeg |
| `initiative.txt` | 祭坛鸣碑、诱攻、登背断角、射云、雷环充碑、截雷与天劫 | `--fresh`、FFmpeg |
| `challenge.txt` | 野外叫阵、侧移、射云、破眼与带电气流雷返 | `--fresh`、FFmpeg |
| `air.txt` | 普通形态滞空与近身时长 | `--fresh` |
| `epic.txt` | 震退、野外掩体、消融、天门失守与龙坠 | `--fresh` |
| `climb.txt` | 双幕转场、破界、登龙、终结、触地雪浪、抽筋/送别与存读 | `--fresh`、FFmpeg |
| `ravine.txt` | 沟壑与石台净空、落地遗体位置 | `--fresh` |
| `return.txt` | 石塔外、玩家近身与竹林旁击杀后的落点和脊柱支撑 | `--fresh` |
| `duel.txt` | 祭坛四幕战斗、神器采集与战后遗体检查 | `--fresh`、FFmpeg（`--timing-only` 测帧间隔，跳过录屏） |
| `field.txt` | 野外四幕战斗 | `--fresh`、FFmpeg（可用 `--timing-only` 跳过录屏） |
| `grove.txt` | 天然竹海遗坛四碑、补给、唤醒与退场 | `--fresh` |
| `ruins.txt` | 实体遗址生成、碰撞、双碑供能与地形保留 | `--fresh`、FFmpeg |
| `arrival.txt` | 遗坛仪式、白龙降临与落地冲击 | `--fresh`、FFmpeg（可用 `--timing-only`） |
| `rise.txt` | 遗址生成顺序帧间隔对比（旧-新-新-旧） | `--fresh --timing-only` |
| `breach.txt` | 龙身撞墙、保护事件取消破坏与放置、同刻重复拦截检查 | `--fresh` |
| `freezing.txt` | 竹林碰撞、皮甲免疫、霜雷引爆、遗风、霜棱开裂与退冰、台阶冰脊 | `--fresh` |

## 多打法平衡验证

日常对照用 `python -B tools/balance.py --fast --styles mixed guard orbitguard --seconds 180`。按改动替换相关打法，保留混合对照。短局只看前三分钟的进度和代价。遇到收益反转、返场或破界问题，再对相关打法使用 `--seconds 600` 复查整场。复盘已有数据直接使用统计脚本。

首次运行前先执行完整构建并预览一次以缓存依赖。每局由 NeoForge 预览模组的 `BalanceTest` 新建独立世界，定位种子 8412 的天然遗坛。`BalancePlayer` 根据客户端视野、提示和已知场地操作，`BalanceLog` 在服务器逐刻记录。`--seeds 41 72` 控制玩家误差和起始绕行方向，白龙保留游戏随机性。`--profiles regular practiced slow` 分别模拟 5、3、8 刻反应延迟。每局从白龙生成开始计时，`melee`、`guard` 和三个禁弓专项全程不补弓。其余允许补弓的近战打法在结界持续 15 秒后可射眼，单列 `assisted`。实际破界方式 `ward_route` 由服务器记录，`strike` 代表近战击首。老日志仍按接雷、离背、断链和切断雷路事件推断，证据不足或冲突记为 `unknown`。

用 `--styles` 选取打法。`orbit` 绕行等窗口，`orbitcall` 加入冷却结束后叫阵，`melee` 只用剑主动追击，`guard` 盾反近战，`bow` 纯弓，`ride` 叫阵或盾反后优先登背，`pylon` 鸣碑、借碑登龙与连碑。`mixed` 混合打法会优先攻击倒地且可接近的龙眼，`ridefirst` 只把这个选择改为优先登背。

专项按需加入。`orbitsteady` 固定绕行方向，`orbitbait` 再加叫阵，`orbitguard` 还会在冲锋时举盾并优先打可接近的倒地龙眼。`phaseorbit` 先用盾反近战打到第二幕，再切为同向绕行叫阵，单列分析。日志的 `passive` 和 `step` 来自服务端选招逻辑，只供复盘，`INTERCEPT` 也可能来自其他连段。`net_turns` 为有方向的净圈数，`path_turns` 将往返转角都计入。

`guardclimb`、`guardbolt`、`guardwire` 都用盾反近战开局，到结界后分别尝试登背、借雷双返、连碑截龙。三种打法全程禁弓，结界期间关闭普通追击，保留各自的专项操作。和 `melee`、`guard`、`mixed` 同组运行可对照击首与射眼的消耗和耗时。

`--fast` 使用原版刻冲刺和 `BalanceClockMixin`，每轮推进一个 50 毫秒游戏刻，每 8 刻绘制一次。`BalanceTest` 同步客户端与集成服务器的刻末事件，逐刻检测准星、按键和服务器结算。加速局要求输入全覆盖，时长和冷却按游戏刻计算。加速与原速分开统计。

进程退出后可用 `python -B tools/balance.py --resume build/balance/<批次>` 续跑。它沿用原时钟与时限，校验模组和测试包、对局终态与采样完整性，仅重跑缺失或不完整的局，原始数据保留在原目录。更改测试代码后需单独建立新批次。

结果在 `build/balance/<批次>/`。`manifest.json` 记录测试条件和 JAR 摘要，每局一个 CSV。`python -B tools/balance_report.py <批次目录> [其他批次目录...]` 合并同版本、同时限的不同对局，在首个目录输出 `summary.csv`。死亡和击杀后保留终局血量到统一时限，`mean_progress` 是全程平均削血百分比，`taken` 是扣除吸收后的实际承伤。登龙距离只表示接近，仍需准星点中才可能上背。

`head180_ticks` 统计前 180 秒玩家眼睛距龙吻或头骨碰撞箱不超过 3 格的刻数。起始水平距离至少 12 格的破势计入 `far_breaks`。失衡倒计时开始减少后、首次登背前，玩家曾在地面进入上述范围的次数记为 `far_ground`。在倒计时首次减少后的第 12 刻，取龙身中心距破势瞬间玩家位置的水平距离，`far_samples` 和 `far_distance` 分别记录有效样本数和单局中位数。旧日志缺少坐标时留空。

`pace180` 比较同水平、同输入种子的前 180 秒削血量与混合打法的比值。`orbit_flag` 标出进度至少为混合打法 90%、承伤低且仍存活、苹果牛排和净耗箭数均不更多且至少一项更少的绕圈局。`slow_flag` 标出进度不超过 75% 且没有上述承伤或消耗优势的主动打法局。两者仅用于筛查，还需复核通关、破界方式和操作量。
