# 霁雪 · 龙娘

Minecraft Java 26.4，Fabric Loader 0.20 及以上、Fabric API、Java 25。首次克隆后，按下方步骤构建并将 setsu-1.0.0+26.4.jar 放入 mods 文件夹。光影可选，贴图不含预烘焙 AO。

有游戏管理员权限的玩家输入 `/setsu` 在前方 2.7 格召唤。也可使用 `/summon setsu:maiden`。龙娘在原地转身关注视线内的玩家，首次进入约 4.5 格时回眸。离开 6 格两秒以上，再次靠近可以重新触发，有 7 秒招呼间隔。主手空手右键近语，潜行空手右键扬翼，主动互动间隔 3 秒。均无增益效果。旧版白龙实体的存档兼容由白龙模组处理。

## 动画

打开 `art/Jixue.blend`。24 fps，1–192 帧待机，193–264 回眸，265–336 近语，337–408 扬翼。409 是结束校验帧。编辑骨架及眼部形态键后保存。保留网格拓扑、顶点顺序和材质，`art/topology.bin` 储存独立 UV 和三角形索引。

在项目根目录运行下列命令。可用环境变量 BLENDER、MC_HOME、MC_VERSION_DIR、JIXUE_JDK 指定 Blender 5.3 可执行文件、本地游戏根目录、Fabric 版本目录名与 JDK 根目录。预览依赖 FFmpeg 和 OptiX。

- `python -B tools/update.py` 从当前工程导出、校验并构建。首次运行会生成未纳入版本控制的 art/motion.bin。
- `python -B tools/update.py --design --preview` 先备份当前工程，按 tools/pose.py 从 art/Base.blend 重建三段动作并输出预览。
- `python -B tools/build.py` 复用已导出的动作，只编译打包。

与已拆分的白龙模组同装时，也可使用霁雪龙珠或 /jixue maiden 召唤。单装请用 /setsu。
