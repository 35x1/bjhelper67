package com.bjhelper;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

/** Dark transparent settings menu. Drawn by hand; clicks are polled from GLFW. */
public class BJScreen extends Screen {

    private static final String[] VALUES = {"A", "2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K", "X"};
    private static final int W = 340, H = 270;
    private static final int WHITE = 0xFFFFFFFF, GRAY = 0xFFAAAAAA, GREEN = 0xFF55FF55;

    private final String frameHash, heldHash;
    private boolean useHeld;
    private TextFieldWidget field;
    private boolean wasDown = true, click;
    private int listening = 0; // 0 none, 1 menu key, 2 table key
    private String flash = "";
    private long flashUntil;

    public BJScreen() {
        super(Text.literal("BJ Helper"));
        frameHash = BJHelper.frameHash();
        heldHash = BJHelper.heldHash();
        useHeld = frameHash == null && heldHash != null;
    }

    @Override
    protected void init() {
        int ox = (width - W) / 2, oy = oy();
        field = new TextFieldWidget(textRenderer, ox + 10, oy + 206, 96, 16, Text.literal(""));
        field.setMaxLength(3);
        field.setPlaceholder(Text.literal("type: 10"));
        addDrawableChild(field);
    }

    private int oy() { return Math.max(2, Math.min(66, height - H - 2)); }

    @Override
    public void renderBackground(DrawContext c, int mx, int my, float d) {
        // intentionally empty: no blur, no dark overlay -> fully transparent menu
    }

    @Override
    public boolean shouldPause() { return false; }

    private String target() { return useHeld ? heldHash : frameHash; }

    private void say(String s) { flash = s; flashUntil = System.currentTimeMillis() + 2500; }

    private void teach(String v) {
        String t = target();
        if (t == null) { say("No map targeted"); return; }
        BJHelper.CARDS.put(t, v);
        BJHelper.save();
        say("Saved: " + (v.equals("X") ? "Skip" : v));
    }

    private boolean btn(DrawContext c, int mx, int my, int x, int y, int w, int h, String label, int color) {
        boolean hover = mx >= x && mx < x + w && my >= y && my < y + h;
        BJHelper.panel(c, x, y, w, h, hover ? 0xD0303030 : 0xC0000000);
        c.drawCenteredTextWithShadow(textRenderer, Text.literal(label), x + w / 2, y + (h - 8) / 2 + 1, color);
        return hover && click;
    }

    private boolean toggle(DrawContext c, int mx, int my, int x, int y, String label, boolean on) {
        boolean hover = mx >= x && mx < x + 155 && my >= y && my < y + 18;
        BJHelper.panel(c, x, y, 155, 18, hover ? 0xD0303030 : 0xC0000000);
        c.drawTextWithShadow(textRenderer, label, x + 6, y + 5, WHITE);
        String st = on ? "ON" : "OFF";
        c.drawTextWithShadow(textRenderer, st, x + 149 - textRenderer.getWidth(st), y + 5, on ? GREEN : GRAY);
        return hover && click;
    }

    /** returns -1 / 0 / +1 */
    private int stepper(DrawContext c, int mx, int my, int x, int y, String label, String value) {
        c.drawTextWithShadow(textRenderer, label, x + 2, y + 5, GRAY);
        int r = 0;
        if (btn(c, mx, my, x + 78, y, 18, 18, "-", WHITE)) r = -1;
        BJHelper.panel(c, x + 98, y, 36, 18, 0xC0000000);
        c.drawCenteredTextWithShadow(textRenderer, Text.literal(value), x + 116, y + 5, WHITE);
        if (btn(c, mx, my, x + 136, y, 18, 18, "+", WHITE)) r = 1;
        return r;
    }

    @Override
    public void render(DrawContext c, int mx, int my, float delta) {
        long handle = client.getWindow().getHandle();
        boolean down = GLFW.glfwGetMouseButton(handle, GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
        click = down && !wasDown;
        wasDown = down;

        // key capture for rebinding
        if (listening != 0) {
            field.setFocused(false);
            for (int k = 32; k <= 348; k++) {
                if (GLFW.glfwGetKey(handle, k) == GLFW.GLFW_PRESS) {
                    if (k != GLFW.GLFW_KEY_ESCAPE) {
                        if (listening == 1) BJHelper.keyOpen = k; else BJHelper.keyTable = k;
                        BJHelper.save();
                    }
                    listening = 0;
                    break;
                }
            }
        }

        int ox = (width - W) / 2, oy = oy();
        int x1 = ox + 10, x2 = ox + 175;
        BJHelper.panel(c, ox, oy, W, H, 0xA0000000);
        c.drawCenteredTextWithShadow(textRenderer, Text.literal("BJ HELPER"), ox + W / 2, oy + 7, WHITE);
        c.drawTextWithShadow(textRenderer, "SETTINGS", x1, oy + 22, GRAY);

        int y = oy + 34;
        if (toggle(c, mx, my, x1, y, "Counter", BJHelper.enabled)) { BJHelper.enabled = !BJHelper.enabled; BJHelper.save(); }
        if (toggle(c, mx, my, x2, y, "Split YOU / HOST", BJHelper.split)) { BJHelper.split = !BJHelper.split; BJHelper.save(); }
        y += 20;
        if (btn(c, mx, my, x1, y, 155, 18, "Host is on my: " + (BJHelper.hostRight ? "RIGHT" : "LEFT"), WHITE)) {
            BJHelper.hostRight = !BJHelper.hostRight; BJHelper.save();
        }
        if (toggle(c, mx, my, x2, y, "Held maps = mine", BJHelper.useHand)) { BJHelper.useHand = !BJHelper.useHand; BJHelper.save(); }
        y += 20;
        if (toggle(c, mx, my, x1, y, "Show card list", BJHelper.showCards)) { BJHelper.showCards = !BJHelper.showCards; BJHelper.save(); }
        if (toggle(c, mx, my, x2, y, "Win / Lose text", BJHelper.verdict)) { BJHelper.verdict = !BJHelper.verdict; BJHelper.save(); }
        y += 20;
        int r = stepper(c, mx, my, x1, y, "Size", String.format("%.2f", BJHelper.uiScale));
        if (r != 0) { BJHelper.uiScale = Math.max(0.5f, Math.min(2f, BJHelper.uiScale + r * 0.25f)); BJHelper.save(); }
        r = stepper(c, mx, my, x2, y, "Opacity", BJHelper.opacity + "%");
        if (r != 0) { BJHelper.opacity = Math.max(10, Math.min(100, BJHelper.opacity + r * 10)); BJHelper.save(); }
        y += 20;
        r = stepper(c, mx, my, x1, y, "Top gap", String.valueOf(BJHelper.topOffset));
        if (r != 0) { BJHelper.topOffset = Math.max(0, Math.min(120, BJHelper.topOffset + r * 4)); BJHelper.save(); }
        r = stepper(c, mx, my, x2, y, "Range", String.valueOf(BJHelper.radius));
        if (r != 0) { BJHelper.radius = Math.max(3, Math.min(24, BJHelper.radius + r)); BJHelper.save(); }
        y += 20;
        String k1 = listening == 1 ? "press a key..." : BJHelper.keyName(BJHelper.keyOpen);
        String k2 = listening == 2 ? "press a key..." : BJHelper.keyName(BJHelper.keyTable);
        if (btn(c, mx, my, x1, y, 155, 18, "Menu key: " + k1, listening == 1 ? 0xFFFFFF55 : WHITE)) listening = 1;
        if (btn(c, mx, my, x2, y, 155, 18, "Table key: " + k2, listening == 2 ? 0xFFFFFF55 : WHITE)) listening = 2;
        y += 20;
        if (btn(c, mx, my, x1, y, 320, 18, "Set table here  (look at the lever first)", WHITE)) {
            BJHelper.setTable(client);
            say("Table saved");
        }

        // ---- teaching
        c.drawTextWithShadow(textRenderer, "TEACH A CARD  (hold the map, or look at it, then open this menu)", x1, oy + 180, GRAY);
        String t = target();
        String status;
        if (t == null) status = "No map found - hold one in your hand or look at a card frame";
        else {
            String known = BJHelper.CARDS.get(t);
            status = (useHeld ? "Held map" : "Framed map") + ": "
                    + (known == null ? "NOT learned" : known.equals("X") ? "Skip" : "= " + known);
        }
        c.drawTextWithShadow(textRenderer, status, x1, oy + 192, t == null ? 0xFFFFAA00 : WHITE);
        if (System.currentTimeMillis() < flashUntil)
            c.drawTextWithShadow(textRenderer, flash, ox + W - 10 - textRenderer.getWidth(flash), oy + 192, GREEN);

        int fy = oy + 206;
        if (btn(c, mx, my, ox + 110, fy, 40, 16, "Save", GREEN)) {
            String v = BJHelper.norm(field.getText());
            if (v == null) say("Type A 2-10 J Q K"); else { teach(v); field.setText(""); }
        }
        if (btn(c, mx, my, ox + 154, fy, 86, 16, "Source: " + (useHeld ? "Held" : "Frame"), WHITE)) useHeld = !useHeld;
        if (btn(c, mx, my, ox + 244, fy, 40, 16, "Forget", WHITE)) {
            if (t != null && BJHelper.CARDS.remove(t) != null) { BJHelper.save(); say("Forgotten"); }
        }
        if (btn(c, mx, my, ox + 288, fy, 42, 16, "Reset", 0xFFFF5555)) {
            BJHelper.CARDS.clear(); BJHelper.save(); say("All cards reset");
        }

        for (int i = 0; i < VALUES.length; i++) {
            String v = VALUES[i];
            int bx = ox + 9 + (i % 7) * 46, by = oy + 228 + (i / 7) * 18;
            if (btn(c, mx, my, bx, by, 42, 16, v.equals("X") ? "Skip" : v, WHITE)) teach(v);
        }

        super.render(c, mx, my, delta); // draws the text field on top
    }
}
