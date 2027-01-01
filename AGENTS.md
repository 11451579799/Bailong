# 白龙 Boss 开发约定

- 在本目录运行命令。需要定位模块时查 PROJECT_MAP.md，优先读改动周围的方法。build/、art/work/、预览存档和旧归档不参与常规搜索。
- 不确定验证范围时用 `python -B tools/check_plan.py [相对路径 ...]`。默认检查 Git 工作区，有其他未提交改动时只传本次涉及的路径。建议仅作参考，跨模块、注册、共用协议、发布或范围不明仍用 full。
- 日常改动完成后运行 `python -B tools/dev.py`。Gradle 自动增量验证。只改文档用 `python -B tools/dev.py docs`。无变化时不重复测试。
- 修改战斗判定、动画或资源时补对应回归用例。涉及跨模块、注册、共用协议、发布或范围不明时用 `python -B tools/dev.py full`，直接运行该命令即可，无需先跑增量验证。
- 改动实际渲染、Mixin、交互时按需运行 `python -B tools/preview.py`。把同一版本的多组场景合并到同一次预览。仅查看目标帧。启动成功与画面验收分开判断。
- 成功只读摘要，失败时查看 Gradle 控制台、`build/reports/tests/test/index.html` 或 `build/preview-neo/preview.log`，定位首个相关错误。不要同时运行多个会写同一缓存或预览世界的任务。
- `--timing-only` 预览自动汇总 DUEL 和 ASCENT 帧时间。复盘已有数据用 `python -B tools/timing_report.py <战斗的 *-timing.csv 或降临的帧 CSV> [其他文件 ...]`，可加 `--target-fps 120` 统计超预算帧。仅比较条件一致且预览验收通过的批次。
- 不把 build/、JAR、资源包或玩家配置加入 Git。需要发布时沿用 README.md 中的打包方式。
