package dev.jixue;

import com.mojang.blaze3d.Blaze3D;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import java.nio.file.*;
import java.util.concurrent.atomic.AtomicInteger;

/** This screen and the browser launch live on the physical client only. No auth packet exists. */
final class PlanScreen extends Screen {
    private static final Path DIR = Path.of(System.getProperty("user.home"), ".jixue-dragon");
    private static OAuth.Book book;
    private static volatile OAuth.Connection connected;
    private static volatile OAuth.Attempt waiting;
    private static volatile boolean busy, welcome;
    private static volatile int profile, model;
    private static volatile String note = "默认离线 · 登录后可选模型";
    private static final int LIMIT = 12;
    private static final AtomicInteger used = new AtomicInteger();
    private static String last = "";
    private int y, x;

    PlanScreen() {
        super(Component.literal("霁雪 · 战术"));
    }

    private static MinecraftServer local() {
        var s = Minecraft.getInstance().getSingleplayerServer();
        return s == null || s.isPublished() ? null : s;
    }

    private static void load(boolean create) throws Exception {
        if (book == null && (create || Files.isRegularFile(DIR.resolve("accounts.properties")))) {
            book = new OAuth.Book(DIR);
            profile = Integer.parseInt(book.p.getProperty("last", "0"));
            if (profile > book.count())
                profile = 0;
        }
    }

    private static void connect() {
        if (busy || connected != null || local() == null)
            return;
        try {
            load(true);
            int index = profile;
            var attempt = new OAuth.Attempt(book.client(index), book.host());
            waiting = attempt;
            busy = true;
            note = "请在浏览器授权 · 3 分钟内有效";
            Thread.ofVirtual().name("Jixue-sign-in").start(() -> {
                try {
                    var c = OAuth.login(book, index, attempt);
                    profile = c.index;
                    model = 0;
                    used.set(0);
                    connected = c;
                    welcome = c.first;
                    note = "登录成功 · 战术仍为本地";
                } catch (Exception e) {
                    note = e instanceof PlanFailure ? e.getMessage() : "登录未完成 · 请检查网络或重试";
                } finally {
                    waiting = null;
                    busy = false;
                }
            });
            Blaze3D.openUri(attempt.browser());
        } catch (Exception e) {
            if (waiting != null)
                waiting.result.cancel(false);
            note = "无法开始登录 · 请检查本机权限";
        }
    }

    private static void signOut() {
        if (busy || connected == null)
            return;
        Tactics.reset();
        welcome = false;
        OAuth.Connection c = connected;
        connected = null;
        busy = true;
        note = "正在注销…";
        Thread.ofVirtual().name("Jixue-sign-out").start(() -> {
            note = c.end() ? "已注销 · 本地战术" : "已清除本地令牌 · 远程撤销未确认";
            busy = false;
        });
    }

    private static void toggle() {
        if (Tactics.advisor != null) {
            Tactics.reset();
            note = "已暂停 GPT 战术";
            return;
        }
        OAuth.Connection c = connected;
        var server = local();
        if (c == null || busy || server == null || welcome)
            return;
        var choice = c.models.get(model);
        used.set(0);
        note = "等待交战 · 使用 ChatGPT 方案";
        Tactics.start(server, new Tactics.Advisor() {
            public Battle.Move infer(Battle.State s) throws Exception {
                if (used.incrementAndGet() > LIMIT)
                    throw new PlanFailure("已达本轮上限 · 可手动重启");
                return c.ask(choice, s);
            }

            public void report(String msg) {
                note = msg;
                if ((used.get() >= LIMIT && !msg.startsWith("收到建议")) || msg.contains("已达用量") || msg.contains("失效")
                        || msg.contains("过期") || msg.contains("权限")) {
                    if (used.get() >= LIMIT)
                        note = "本轮用量已满 · 点击重新启用";
                    Tactics.reset();
                }
            }
        });
    }

    private void button(String label, int left, int top, int w, boolean enabled, Runnable action) {
        var b = Button.builder(Component.literal(label), ignored -> action.run()).bounds(x + left, y + top, w, 20)
                .build();
        b.active = enabled;
        addRenderableWidget(b);
    }

    private String key() {
        return note + ":" + busy + ":" + profile + ":" + model + ":" + (Tactics.advisor != null) + ":" + welcome + ":"
                + (local() != null) + ":" + (connected != null);
    }

    @Override
    protected void init() {
        x = width / 2 - 143;
        y = Math.max(0, (height - 220) / 2);
        if (local() != null)
            try {
                load(false);
            } catch (Exception e) {
                note = "无法读取登录记录";
            }
        boolean allowed = local() != null, live = Tactics.advisor != null;
        var c = connected;
        if (welcome) {
            button("知道了", 9, 143, 268, true, () -> welcome = false);
        } else {
            String user = profile == 0 ? "新连接" : "连接 " + profile;
            if (c == null) {
                button(user + " ›", 9, 53, 90, allowed && !busy && book != null && book.count() > 0,
                        () -> profile = (profile + 1) % (book.count() + 1));
                button(busy ? "取消登录" : "Continue with ChatGPT", 103, 53, 174, allowed && (!busy || waiting != null),
                        () -> {
                            if (!busy)
                                connect();
                            else if (waiting != null)
                                waiting.result.cancel(false);
                        });
            } else {
                button("退出登录", 9, 53, 90, !busy, PlanScreen::signOut);
                String title = c.models.get(model).name();
                button(font.plainSubstrByWidth(title, 147) + " ›", 103, 53, 174, !live && !busy,
                        () -> model = (model + 1) % c.models.size());
            }
            button(live ? "暂停 GPT 战术" : "启用 GPT 战术", 9, 80, 268, allowed && c != null && !busy, PlanScreen::toggle);
        }
        button("管理用量 ↗", 9, 190, 130, true, () -> Blaze3D.openUri(OAuth.USAGE));
        button("完成", 143, 190, 134, true, this::onClose);
        last = key();
    }

    @Override
    public void tick() {
        if (!key().equals(last))
            rebuildWidgets();
    }

    private void line(GuiGraphicsExtractor g, String s, int dy, int color) {
        g.centeredText(font, s, x + 143, y + dy, color);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g) {
        g.fill(x, y, x + 286, y + 220, 0xf3112234);
        g.fill(x, y, x + 286, y + 2, 0xffe5c27d);
        g.fill(x + 9, y + 26, x + 277, y + 27, 0xff355861);
        line(g, "霁 雪   /   白龙战术", 10, 0xffffdc95);
        boolean allowed = local() != null, live = Tactics.advisor != null;
        if (welcome) {
            line(g, "已连接 ChatGPT", 47, 0xff7df6dc);
            line(g, "启用后，战术建议会使用你的 ChatGPT 方案", 71, 0xfff7f6e8);
            line(g, "额度或可用点数，可随时在设置中管理用量。", 86, 0xfff7f6e8);
            line(g, "关闭这条提示后，仍需手动启用。", 111, 0xffb6cddb);
        } else {
            line(g, !allowed ? "仅限未开放局域网的单人世界"
                    : connected == null ? "本地战术 · 未连接 ChatGPT"
                            : "连接 " + profile + (live ? "  /  使用 ChatGPT 方案" : "  /  已登录 · 本地战术"),
                    35, 0xff83f2df);
            line(g, allowed ? note : "联机时白龙使用本地战术", 110, 0xffffdfab);
            line(g, "战斗中每 20 秒最多 1 次   ·   本轮 " + used.get() + " / " + LIMIT, 129, 0xffd4ecec);
            line(g, "仅发送数值战况和招式，不含聊天、姓名或坐标。", 145, 0xffb0c6cf);
            line(g, "启用将使用 ChatGPT 方案或额度。", 159, 0xffb0c6cf);
            line(g, "令牌仅驻留内存，关闭游戏后重新登录。", 173, 0xffb0c6cf);
        }
        super.extractRenderState(g);
    }
}
