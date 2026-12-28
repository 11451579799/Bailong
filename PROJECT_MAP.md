# 白龙开发索引

所有命令在 Bailong/Boss 下运行。生产源码在 src/dev/jixue，测试在 test/dev/jixue。

| 任务 | 先查这些入口 | 定向验证 |
|---|---|---|
| 首领状态、伤害、阶段、联机同步 | WhiteDragon、AttackCycle、Battle、StrikeZone、StormBanks、StormEye、CombatMechanics、BossConfig | combat，共享状态改动用 full |
| 飞行、骨骼、碰撞 | Flight、BodyFlow、PursuitPath、DragonPart、DragonTerrain、MotionTrack | flight，改动主模拟用 full |
| 血条、镜头、局部风暴、提示 | BossHud、Presentation、CameraImpulse、BossAtmosphere、mixin/ | hud、预览 |
| 绘制、特效、雷链 | JixueClient、JixueRenderers、FrostArt、FrostFloor、EclipseIce、StormClouds、StrikeEffects、FrostPattern、LightningBeam | fx、预览 |
| 祭坛、世界生成、物品、实体 | Jixue、ModBlocks、CloudseaSanctum、RuinLayout、RuinCourt、ModItems、ModEntities、Setsu、各 Item 和 Entity | full、对应预览 |
| 战术与登录 | Tactics、OAuth、PlanScreen | full，使用本地模拟响应 |
| 模型、配色、动画 | art/src/dragon_colors.py、materials/、flight_storage.py，输入在 art/work/ | full |
| 玩法资源、语言、声音映射 | art/src/content_pack.py、resources/、build.py | full |
| 构建和依赖 | tools/dev.py、tools/verify.py、build.py、BossEnv.py | full |

## 验证与缓存

- L0 文档检查用 `python -B tools/dev.py docs`，检查 Git 已跟踪 Markdown 的空白错误。新文档需直接检查内容。
- L1 日常用 `python -B tools/dev.py`。可加 hud、combat、flight 或 fx 强制跑一组。hud 覆盖表现和战斗数学，combat 另测连段、反击和地形，flight 覆盖轨迹、物理和地形，fx 覆盖配色、表现与飞行。定向测试不能代替实机画面验收。
- L2 用 `python -B tools/dev.py full` 强制全量编译、生成资源并跑完整离线测试。首次自动运行、未分类改动、跨组改动、缓存损坏时自动跑完整测试。自动扩大测试范围仍可复用无关产物。
- 开发入口按内容哈希缓存共享类、客户端类、模型配色、动画、静态及玩法资源、测试类。测试通过后发布根目录 JAR。无变化时只复用结果。需要详细日志时加 `--verbose`。旧入口 `python -B build.py test` 保留。
- L3 用 `python -B tools/preview.py` 自动确认构建后启动隔离客户端。默认在 build/preview 下复用 JixuePreview 世界，召唤白龙、截图并移除。加 `--fresh` 使用独立新世界，适用于生成、破坏与持久化测试。不要指向真实游戏目录。
- `python -B tools/preview.py a.txt b.txt --crop 230 0 810 112` 在同一进程顺序运行两份可信本地计划。每行可写服务器命令（不加斜线）、WAIT 毫秒或 PIC 简单文件名（不加扩展名）。计划之间保留状态，结束自动退出。单次计划总时长建议不超过 90 秒。截图在 build/preview/screenshots 下，裁剪保留原图。检查命令执行结果和画面时按需查日志和截图。
- 变更 Java 后需重启客户端加载新 JAR。预览工具独立于正式模组，默认使用离线测试账号。正式打包前用 full，实机通过后运行 `python -B release.py --compact --tested build/preview/mods/jixue.jar`。

- 双形态对比用 `python -B tools/preview.py --fresh tools/preview/scale.txt`。CIRCUIT 以相同机位录制两次出场并核对实体和 16 个部位。BREACH 用生存角色分两次加速降血，检查三阶段断链、倒塔和符印保留。两种录制均需要 FFmpeg。
- EYE_TRIAL 在破势后寻找可站立的脸侧位置，空手命中龙眼。紧接着的 HORN_TRIAL 继续用正常近战间隔攻击，按每击实际命中的方向验证双角破坏。
- `python -B tools/preview.py --fresh tools/preview/initiative.txt` 用原版按键验证鸣碑、诱攻、登背断右角、射云断雷路、雷环充碑、右键截雷和光柱反击。天劫期间移除抗性，检查两圈走位和血量。野外用 `tools/preview/challenge.txt` 验证叫阵、侧移、射散转动的乌云、第一雷消失和第二雷命中、三箭破眼、带电气流雷返。两者都用脚本加速血量阶段，保留抗击退，指定环境引雷时机。祭坛路线在阶段间重置接近位置。两者都需 FFmpeg。
- `air.txt` 记录普通形态滞空与近身时长。`climb.txt` 验证末段弹反、登龙、脱离和终结，并用 FALL 和 SINEW 录制触地雪浪、抽筋与回弹，检查遗体存读、重战、送别和腾跃。需安装 FFmpeg。`ravine.txt` 检查沟壑与石台上的全身净空和落地后的遗体位置。`duel.txt` 还会检查浮桥退场后主台上的遗体并拍摄全景。`field.txt` 单独验证野外三阶段战斗。这些场景使用 `--fresh` 隔离世界。
- `python -B tools/preview.py --fresh tools/preview/return.txt` 单独复现斜塔外低空击杀和龙颌下贴身击杀，检查主台落点、龙首与玩家的间距以及 88 个脊柱点的地面支撑。
- 单独测对战帧间隔用 `python -B tools/preview.py --fresh --timing-only tools/preview/duel.txt`。DUEL 保留跟踪镜头、逐刻轨迹和帧时间统计，跳过录屏读回与编码。测试中仍有帧率上限。
- 实体遗址用 `python -B tools/preview.py --fresh tools/preview/ruins.txt`。需要 FFmpeg。RuinLayout 生成方块坐标和顺序，RuinCourt 按维度保存落砖位置和退场进度。REVEAL 录制召唤，RUINS 检查碰撞、双碑供能和地形保留。
- 单龙录屏用 `python -B tools/preview.py --fresh tools/preview/duel.txt`，需要 PATH 中的 FFmpeg。只录制 1280×800 游戏画面，不采集桌面或声音。测试角色使用抗性、恢复和定时攻击，便于检查三个阶段，不能代表自然通关难度。RELIC_TRIAL 验证图案通道、龙珠召唤与消耗、镐采集和失败退款，DUEL 记录游戏帧间隔及抽样帧率，输出保存在 build/preview。逐刻记录包含招式、蓄力时刻、玩家高度和碰撞状态。脱离战场会中断录制。
- 光影预览加 `--shader "光影包文件名.zip"`。从所选实例读取已安装的 Iris、Sodium 和光影包，独立输出至 build/preview-iris，不更新玩家实例的配置。光影主画面默认在写入顶点前剔除背向镜头的龙身面。对比时可仅对预览进程传入 JVM 参数 `-Djixue.disableFaceCulling=true`，比较相同招式和视角的帧耗时，避免把录制帧率或后台限帧当成渲染性能。
