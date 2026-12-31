package pl.potki;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.potion.Potion;
import net.minecraft.registry.Registries;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.text.Text;
import java.util.List;
import java.util.function.LongConsumer;

public class PotkiScreen extends Screen {
    private static final int W = 360, H = 220, ROWS = 6;
    private boolean settings = false;
    private int page = 0, x, y;

    public PotkiScreen() { super(Text.literal("Potki Bot")); }

    private void button(String label, int bx, int by, int bw, Runnable r) {
        addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> r.run()).dimensions(bx, by, bw, 18).build());
    }

    private void field(int bx, int by, long value, LongConsumer set) {
        TextFieldWidget f = new TextFieldWidget(textRenderer, bx, by, 58, 18, Text.empty());
        f.setText(Long.toString(value));
        f.setChangedListener(s -> {
            try { set.accept(s.isEmpty() ? 0 : Long.parseLong(s)); } catch (NumberFormatException ignored) {}
        });
        addDrawableChild(f);
    }

    private List<RegistryEntry.Reference<Potion>> potions() { return Registries.POTION.streamEntries().toList(); }

    private int pages() {
        int n = settings ? potions().size() : Config.I.history.size();
        int per = settings ? ROWS : 10;
        return Math.max(1, (n + per - 1) / per);
    }

    @Override
    protected void init() {
        x = (width - W) / 2;
        y = (height - H) / 2;
        button("Historia", x + 6, y + 20, 60, () -> { settings = false; page = 0; clearAndInit(); });
        button("Ustawienia", x + 70, y + 20, 70, () -> { settings = true; page = 0; clearAndInit(); });
        button(Bot.running ? "STOP" : "START", x + W - 66, y + 20, 60, () -> { Bot.toggle(); close(); });
        button("<", x + 6, y + H - 22, 20, () -> { page = Math.max(0, page - 1); clearAndInit(); });
        button(">", x + 30, y + H - 22, 20, () -> { page = Math.min(pages() - 1, page + 1); clearAndInit(); });
        if (!settings) return;

        button("Forma: " + Config.I.form.replace("_potion", ""), x + 146, y + 20, 100, () -> {
            Config.I.form = switch (Config.I.form) {
                case "splash_potion" -> "lingering_potion";
                case "lingering_potion" -> "potion";
                default -> "splash_potion";
            };
            clearAndInit();
        });
        var list = potions();
        for (int r = 0; r < ROWS && page * ROWS + r < list.size(); r++) {
            Config.Potion c = Config.I.potion(list.get(page * ROWS + r).getIdAsString());
            int ry = y + 56 + r * 22;
            button(c.buy ? "§aKUP" : "§cOFF", x + 138, ry, 34, () -> { c.buy = !c.buy; clearAndInit(); });
            field(x + 176, ry, c.buyMax, v -> c.buyMax = v);
            field(x + 236, ry, c.sellMin, v -> c.sellMin = v);
            field(x + 296, ry, c.sellAlone, v -> c.sellAlone = v);
        }
    }

    @Override
    public void renderBackground(DrawContext ctx, int mx, int my, float delta) {
        ctx.fill(0, 0, width, height, 0x80100018);
        ctx.fill(x - 2, y - 2, x + W + 2, y + H + 2, 0xFFB266FF);
        ctx.fill(x, y, x + W, y + H, 0xF02A0A4A);
        ctx.fill(x, y, x + W, y + 16, 0xFF6A1FB5);
    }

    private void text(DrawContext ctx, String s, int tx, int ty) {
        ctx.drawTextWithShadow(textRenderer, s, tx, ty, 0xFFE9D5FF);
    }

    @Override
    public void render(DrawContext ctx, int mx, int my, float delta) {
        super.render(ctx, mx, my, delta);
        text(ctx, "Potki Bot | " + Bot.status, x + 6, y + 4);
        text(ctx, (page + 1) + "/" + pages(), x + 56, y + H - 17);
        Config c = Config.I;
        if (settings) {
            text(ctx, "Potka", x + 6, y + 44);
            text(ctx, "Kup max", x + 176, y + 44);
            text(ctx, "Sprz. min", x + 236, y + 44);
            text(ctx, "Brak ofert", x + 296, y + 44);
            var list = potions();
            for (int r = 0; r < ROWS && page * ROWS + r < list.size(); r++) {
                String n = Bot.name(list.get(page * ROWS + r));
                text(ctx, textRenderer.trimToWidth(n, 128), x + 6, y + 61 + r * 22);
            }
        } else {
            text(ctx, "Kupione: " + c.bought + " za " + c.spent + "$", x + 6, y + 44);
            text(ctx, "Sprzedane: " + c.sold + " za " + c.earned + "$", x + 190, y + 44);
            text(ctx, "Zysk: " + (c.earned - c.spent) + "$", x + 6, y + 56);
            for (int r = 0; r < 10 && page * 10 + r < c.history.size(); r++) {
                Config.Entry e = c.history.get(page * 10 + r);
                text(ctx, e.time + "  " + e.type + "  " + e.name.replace("minecraft:", "") + "  " + e.price + "$",
                        x + 6, y + 72 + r * 12);
            }
        }
    }

    @Override
    public void removed() { Config.save(); }

    @Override
    public boolean shouldPause() { return false; }
}
