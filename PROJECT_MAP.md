# 白龙 3.1 开发索引

在 `Bailong/Boss` 下运行命令。安装、配置、构建和发布见 [README](README.md)。Java 包以 `dev.jixue` 为根，通用入口是 `src/main/java/dev/jixue/Jixue.java`，客户端入口是 `src/client/java/dev/jixue/client/JixueClient.java`。JUnit 用例在 `src/test/java`，实机驱动在 `src/preview/java`。

## 按改动定位

| 任务 | 包与入口 | 相关测试 |
| --- | --- | --- |
| 阶段、14% 结界、招式与连段 | `combat` 的 `Battle`、`CombatDirector`、`AttackCycle`、`MoveSpec`、`CombatMechanics`，`entity` 的 `WhiteDragon`、`DragonManeuvers`、`FrostDome`、`StormEye` | `BattleTest`、`DirectorTest`、`AttackTest`、`CombatMechanicsTest` |
| 部位伤害、破势与掉落 | `entity` 的 `DragonDamage`、`StrikeResolution`、`DragonLoot`、`DragonRemains`，`combat/StrikeZone` | `AttackTest`、`LandingTest` |
| 配置与地形保护 | `config/BossConfig`、`entity/DragonTerrain`、`world/RuinCourt` | `BossConfigTest`、`TerrainTest` |
| 飞行、骨骼、碰撞与登背 | `flight` 的 `Flight`、`FlightSolver`、`FlightContacts`、`FlightCollider`、`BodyFlow`、`PursuitPath`、`MotionTrack`、`RenderPose`，`entity` 的 `DragonPart`、`SpineRiding`、`CourtLanding` | `FlightTest`、`MotionStorageTest`、`LandingTest` |
| 战斗同步与提示 | `network` 的 `CombatFrame`、`CombatSync`、`RideSignal`、`StormSignal`，`combat/Presentation`、`client/BossHud`、`client/CameraImpulse` | `CombatSyncTest`、`PresentationTest` |
| 预警、风暴与冰场 | `combat` 的 `Telegraph`、`FrostPattern`、`StormBanks`，`client` 的 `BossAtmosphere`、`StormHorizon`、`StormClouds`、`FrostArt`、`FrostGeometry`、`VoxelDraw` | `FrostPatternTest`、`SpectacleTest` |
| 竹海遗坛、遗址与石门 | `world` 的 `SanctumStructure`、`CloudseaSanctum`、`BambooGrove`、`RuinLayout`、`RuinCourt`、`FrostPass`、`WindEye`，`entity/FrostSentinel` | `RuinLayoutTest`、`SentinelTest` |
| 寻坛、锻造、护符、神器与联动 | `content` 的 `AstrolabeItem`、`ModItems`、`Charms`、`CloudCleaverItem`、`MirrorAegisItem`、`SkyPearlItem`、`Setsu`，`mixin/GalePlumeMixin` | `wave3.txt`、`grove.txt` |
| 模型、配色、光影与批处理 | `client` 的 `DragonRig`、`DragonRenderer`、`DragonPalette`、`IrisCompat`、`JixueRenderers`，`mixin/DragonRigMixin` | `RenderingTest`、`ClientResourcesTest` |
| 配乐、音效与唱片 | `client/BossMusic`、`combat/ScoreMix`、`content/BossSounds`、`entity/DragonVoice` | `wave2.txt` |

## 资源与验证

- `src/main/resources` 存放 Fabric 元数据、Mixin 配置、`assets/jixue` 下的语言、音效和贴图，以及 `data` 下的配方、标签与世界生成数据。
- `build.gradle` 调用 `art/src/bake.py` 分别烘焙配色、动作和精灵图。配色见 `dragon_colors.py` 与 `materials/`，动作见 `flight_storage.py` 与 `sentinel.py`，物品与环境见 `sprites.py`、`ruins.py` 和 `storm.py`，均在 `art/src/` 下。
- 镇龙石傀源稿为 `art/Sentinel.blend`。烘焙读取 `art/work/frost_sentinel.bbmodel`，核对 `assets/jixue/textures/entity/frost_sentinel.png`（128×128），输出 `dev/jixue/sentinel.bin`。`SentinelTest` 覆盖五套动画。
- `python -B tools/dev.py` 调用 `verifyMod`，按 Gradle 输入增量执行。`python -B tools/dev.py full` 强制重跑，依赖已缓存时可加 `--offline`。`tools/check_jar.py` 检查入口、资源引用与配色包。失败时先看控制台，JUnit 报告在 `build/reports/tests/test/index.html`。
- 只查飞行用 `.\gradlew.bat test --tests '*FlightTest'`，替换类名可选其他 JUnit 用例。只查美术脚本用 `python -B -m unittest discover -s test -p "test_*.py" -v`。仅修改文档用 `python -B tools/dev.py docs`。

## 实机计划

预览从本机 Minecraft 26.4 Fabric 实例读取客户端、库、资源及 Fabric API。`MC_HOME` 指向 `.minecraft`，`MC_VERSION_DIR` 指定 `versions` 下的实例目录名。脚本先验证模组，再将 `build/studio/studio.jar` 和模组复制到 `build/preview` 的隔离实例。`--shader "包名.zip"` 使用 `build/preview-iris`，需在原实例安装 Iris、Sodium 和指定光影包。

```powershell
python -B tools/preview.py --fresh tools/preview/wave2.txt tools/preview/wave3.txt
```

不传计划时使用默认白龙截图场景。`--fresh` 新建隔离世界，`--crop x y w h` 指定截图区域，`--profile` 记录 JFR。`DUEL` 和 `ASCENT` 可用 `--timing-only` 跳过录制，或用 `--body-trace` 追踪脊柱姿态（不要用于性能测量）。`Studio` 分派 `tools/preview/` 下的计划，`Duel`、`DuelTrace` 和 `BodyTrace` 负责跟拍采样。

| 计划 | 用途 | 选项与依赖 |
| --- | --- | --- |
| `palette.txt` | 固定机位核对碧霄、月白、资源重载后保留月白及恢复自动配色 | `--fresh`，可选 `--shader` |
| `wave2.txt` | 四态配乐、唱片让位、远离静音、预警与风暴远景 | `--fresh` |
| `wave3.txt` | 石门、风眼、变形清珠、祝福与结界 | `--fresh` |
| `sentinel.txt` | 镇龙石傀正面、斜侧与重砸 | `--fresh` |
| `ice.txt` | 霜息与冰霰 VFX | `--fresh`、FFmpeg |
| `bloom.txt` | STAR 与 PETAL 表现 | `--fresh`、FFmpeg |
| `scale.txt` | 双形态体型对比、16 部位与三阶段断链/倒塔 | `--fresh`、FFmpeg |
| `initiative.txt` | 祭坛鸣碑、诱攻、登背断角、射云、雷环充碑、截雷与天劫 | `--fresh`、FFmpeg |
| `challenge.txt` | 野外叫阵、侧移、射云、破眼与带电气流雷返 | `--fresh`、FFmpeg |
| `air.txt` | 普通形态滞空与近身时长 | `--fresh` |
| `epic.txt` | 震退、野外掩体、消融、天门失守与龙坠 | `--fresh` |
| `climb.txt` | 双幕转场、破界、登龙、终结、触地雪浪、抽筋/送别与存读 | `--fresh`、FFmpeg |
| `ravine.txt` | 沟壑与石台净空、落地遗体位置 | `--fresh` |
| `return.txt` | 低空与贴身击杀后的主台落点及脊柱支撑 | `--fresh` |
| `duel.txt` | 单龙三阶段录屏、神器采集与遗体全景 | `--fresh`、FFmpeg（`--timing-only` 测帧间隔，跳过录屏） |
| `field.txt` | 野外三阶段战斗 | `--fresh`、FFmpeg |
| `grove.txt` | 天然竹海遗坛四碑、补给、唤醒与退场 | `--fresh` |
| `ruins.txt` | 实体遗址生成、碰撞、双碑供能与地形保留 | `--fresh`、FFmpeg |
| `arrival.txt` | 遗坛仪式、白龙降临与落地冲击 | `--fresh`、FFmpeg（可用 `--timing-only`） |
| `rise.txt` | 遗址生成顺序帧间隔对比（旧-新-新-旧） | `--fresh --timing-only` |
| `freezing.txt` | 皮革护甲免疫、霜雷引爆、遗风、霜棱连锁开裂与退冰 | `--fresh` |

对比背面剔除耗时时可向预览进程传入 `-Djixue.disableFaceCulling=true`。
