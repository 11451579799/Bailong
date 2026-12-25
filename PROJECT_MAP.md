# 白龙开发索引

所有命令在 Bailong/Boss 下运行。生产源码在 src/dev/jixue，测试在 test/dev/jixue。

| 任务 | 先查这些入口 | 定向验证 |
|---|---|---|
| 首领状态、伤害、阶段、联机同步 | WhiteDragon、Battle、CombatMechanics、BossConfig | combat，共享状态改动用 full |
| 飞行、骨骼、碰撞 | Flight、BodyFlow、PursuitPath、DragonPart、DragonTerrain、MotionTrack | flight，改动主模拟用 full |
| 血条、镜头、雾、提示 | BossHud、Presentation、CameraImpulse、BossAtmosphere、mixin/ | hud、预览 |
| 绘制、特效、雷链 | JixueClient、JixueRenderers、FrostArt、FrostFloor、EclipseIce、LightningBeam | fx、预览 |
| 祭坛、世界生成、物品、实体 | Jixue、ModBlocks、CloudseaSanctum、ModItems、ModEntities、各 Item 和 Entity | full、对应预览 |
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

- 单龙录屏用 `python -B tools/preview.py --fresh tools/preview/duel.txt`，需要 PATH 中的 FFmpeg。只录制 1280×800 游戏画面，不采集桌面或声音。测试角色使用抗性、恢复和定时攻击，便于检查三个阶段，不能代表自然通关难度。RELIC_TRIAL 验证镐采集和失败退款，DUEL 记录游戏帧间隔及抽样帧率，输出保存在 build/preview。
- 光影预览加 `--shader "光影包文件名.zip"`。从所选实例读取已安装的 Iris、Sodium 和光影包，独立输出至 build/preview-iris，不更新玩家实例的配置。
