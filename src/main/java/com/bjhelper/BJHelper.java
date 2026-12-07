package com.bjhelper;

import com.google.gson.*;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.entity.Entity;
import net.minecraft.entity.decoration.ItemFrameEntity;
import net.minecraft.item.FilledMapItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.map.MapState;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.CRC32;

public class BJHelper implements ClientModInitializer {

    // map hash -> "A","2".."10","J","Q","K" or "X" (ignored: suits / decoration)
    static final Map<String, String> CARDS = new LinkedHashMap<>();

    // ---- settings (all editable in the F7 menu, saved to config/bjhelper.json)
    static boolean enabled = true;
    static boolean split = true;       // separate YOU / HOST panels
    static boolean hostRight = true;   // host is on your RIGHT (false = LEFT)
    static boolean useHand = true;     // maps you hold count as YOUR cards
    static boolean verdict = false;    // WIN / LOSE text
    static boolean showCards = true;   // list of cards under the number
    static float uiScale = 1.0f;
    static int opacity = 70;           // panel opacity in %
    static int topOffset = 6;
    static int radius = 8;
    static int keyOpen = GLFW.GLFW_KEY_F7;
    static int keyTable = GLFW.GLFW_KEY_B;

    static Vec3d center;               // table centre (optional, "Set table")
    static double rx, rz;              // "right" as seen from the viewer
    static Summary summary = new Summary();
    static int tick;
    static boolean openDown, tableDown;

    static final Path CFG = FabricLoader.getInstance().getConfigDir().resolve("bjhelper.json");
    static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    @Override
    public void onInitializeClient() {
        load();

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (mc.getWindow() != null) {
                long h = mc.getWindow().getHandle();
                boolean o = GLFW.glfwGetKey(h, keyOpen) == GLFW.GLFW_PRESS;
                if (o && !openDown && mc.currentScreen == null) mc.setScreen(new BJScreen());
                openDown = o;
                boolean t = GLFW.glfwGetKey(h, keyTable) == GLFW.GLFW_PRESS;
                if (t && !tableDown && mc.currentScreen == null) setTable(mc);
                tableDown = t;
            }
            if (++tick % 4 == 0) summary = compute(mc);
        });

        HudElementRegistry.addLast(Identifier.of("bjhelper", "counter"), (ctx, tc) -> render(ctx));

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> {
            var root = ClientCommandManager.literal("bj");
            root.then(ClientCommandManager.literal("learn")
                    .then(ClientCommandManager.argument("value", StringArgumentType.word()).executes(c -> {
                        String v = norm(StringArgumentType.getString(c, "value"));
                        String h = targetHash();
                        if (v == null || h == null) { msg("Look at a card map first. Values: A 2-10 J Q K X"); return 0; }
                        CARDS.put(h, v); save();
                        msg("Learned = " + v); return 1;
                    })));
            dispatcher.register(root);
        });
    }

    // ------------------------------------------------------------- helpers
    static void msg(String s) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player != null) mc.player.sendMessage(Text.literal("[BJ] " + s), false);
    }

    static String norm(String s) {
        if (s == null) return null;
        s = s.trim().toUpperCase(Locale.ROOT);
        if (s.equals("1")) s = "A";
        if (s.equals("IGNORE")) s = "X";
        return s.matches("A|2|3|4|5|6|7|8|9|10|J|Q|K|X") ? s : null;
    }

    static String hash(ItemStack st, World w) {
        if (st == null || !st.isOf(Items.FILLED_MAP) || w == null) return null;
        MapState ms = FilledMapItem.getMapState(st, w);
        if (ms == null) return null;
        CRC32 crc = new CRC32();
        crc.update(ms.colors);
        return Long.toHexString(crc.getValue());
    }

    /** map in the item frame you are looking at */
    static String frameHash() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null) return null;
        Entity e = mc.targetedEntity;
        if (e instanceof ItemFrameEntity f) return hash(f.getHeldItemStack(), mc.world);
        return null;
    }

    /** map in your main hand */
    static String heldHash() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null) return null;
        return hash(mc.player.getMainHandStack(), mc.world);
    }

    static String targetHash() {
        String h = frameHash();
        return h != null ? h : heldHash();
    }

    static void setTable(MinecraftClient mc) {
        if (mc.player == null) return;
        HitResult hr = mc.crosshairTarget;
        Vec3d c = new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
        if (hr instanceof BlockHitResult b && hr.getType() == HitResult.Type.BLOCK) c = Vec3d.ofCenter(b.getBlockPos());
        else if (hr instanceof EntityHitResult er) c = new Vec3d(er.getEntity().getX(), er.getEntity().getY(), er.getEntity().getZ());
        center = c;
        double yaw = Math.toRadians(mc.player.getYaw());
        rx = -Math.cos(yaw);
        rz = -Math.sin(yaw);
        save();
        msg("Table saved.");
    }

    static String keyName(int k) {
        if (k >= 290 && k <= 314) return "F" + (k - 289);
        switch (k) {
            case 32: return "SPACE";
            case 257: return "ENTER";
            case 258: return "TAB";
            case 259: return "BACKSPACE";
            case 262: return "RIGHT";
            case 263: return "LEFT";
            case 264: return "DOWN";
            case 265: return "UP";
            case 280: return "CAPS";
            case 340: case 344: return "SHIFT";
            case 341: case 345: return "CTRL";
            case 342: case 346: return "ALT";
            default:
                String n = GLFW.glfwGetKeyName(k, 0);
                return n != null ? n.toUpperCase(Locale.ROOT) : "KEY" + k;
        }
    }

    // ------------------------------------------------------------- scanning
    static class Summary {
        List<String> you = new ArrayList<>(), host = new ArrayList<>();
        int unknown;
    }

    static void add(Summary s, boolean hostSide, ItemStack st, World w, boolean countUnknown) {
        String h = hash(st, w);
        if (h == null) return;
        String v = CARDS.get(h);
        if (v == null) { if (countUnknown) s.unknown++; return; }
        if (v.equals("X")) return;
        (hostSide ? s.host : s.you).add(v);
    }

    static Summary compute(MinecraftClient mc) {
        Summary s = new Summary();
        if (!enabled || mc.world == null || mc.player == null) return s;

        Vec3d me = new Vec3d(mc.player.getX(), mc.player.getY(), mc.player.getZ());
        Vec3d origin = center != null ? center : me;
        Box box = new Box(origin, origin).expand(radius);
        List<ItemFrameEntity> frames = new ArrayList<>();
        for (ItemFrameEntity f : mc.world.getEntitiesByClass(ItemFrameEntity.class, box, e -> true))
            if (f.getHeldItemStack().isOf(Items.FILLED_MAP)) frames.add(f);

        // reference point + "right" direction used to tell the two sides apart
        Vec3d ref; double rrx, rrz;
        if (center != null) { ref = center; rrx = rx; rrz = rz; }
        else {
            double yaw = Math.toRadians(mc.player.getYaw());
            rrx = -Math.cos(yaw); rrz = -Math.sin(yaw);
            if (frames.size() >= 3) {
                double ax = 0, az = 0;
                for (ItemFrameEntity f : frames) { ax += f.getX(); az += f.getZ(); }
                ref = new Vec3d(ax / frames.size(), 0, az / frames.size());
            } else ref = me;
        }

        for (ItemFrameEntity f : frames) {
            ItemStack st = f.getHeldItemStack();
            if (!split) { add(s, false, st, mc.world, true); continue; }
            double side = (f.getX() - ref.x) * rrx + (f.getZ() - ref.z) * rrz;
            if (Math.abs(side) < 0.6) continue; // middle column
            boolean right = side > 0;
            add(s, hostRight == right, st, mc.world, true);
        }
        if (useHand) {
            add(s, false, mc.player.getMainHandStack(), mc.world, false);
            add(s, false, mc.player.getOffHandStack(), mc.world, false);
        }
        return s;
    }

    static int total(List<String> cards) {
        int t = 0, aces = 0;
        for (String v : cards) {
            switch (v) {
                case "A" -> { aces++; t += 1; }
                case "J", "Q", "K" -> t += 10;
                default -> t += Integer.parseInt(v);
            }
        }
        if (aces > 0 && t + 10 <= 21) t += 10;
        return t;
    }

    // ------------------------------------------------------------------ HUD
    /** black rounded-ish translucent box (no overlapping fills, so alpha stays even) */
    static void panel(DrawContext c, int x, int y, int w, int h, int color) {
        c.fill(x + 2, y, x + w - 2, y + h, color);
        c.fill(x + 1, y + 1, x + 2, y + h - 1, color);
        c.fill(x + w - 2, y + 1, x + w - 1, y + h - 1, color);
        c.fill(x, y + 2, x + 1, y + h - 2, color);
        c.fill(x + w - 1, y + 2, x + w, y + h - 2, color);
    }

    static void textC(DrawContext c, TextRenderer tr, String t, float cx, float y, float sc, int col) {
        var m = c.getMatrices();
        m.pushMatrix();
        m.translate(cx - tr.getWidth(t) * sc / 2f, y);
        m.scale(sc, sc);
        c.drawTextWithShadow(tr, t, 0, 0, col);
        m.popMatrix();
    }

    static void drawPanel(DrawContext c, TextRenderer tr, int x, int y, int w, int h,
                          String label, List<String> cards, int bg, float u) {
        panel(c, x, y, w, h, bg);
        int t = total(cards);
        textC(c, tr, label, x + w / 2f, y + 4 * u, 0.8f * u, 0xFFAAAAAA);
        int col = t > 21 ? 0xFFFF5555 : t == 21 ? 0xFF55FF55 : 0xFFFFFFFF;
        textC(c, tr, String.valueOf(t), x + w / 2f, y + 13 * u, 2.4f * u, col);
        if (showCards)
            textC(c, tr, cards.isEmpty() ? "-" : String.join(" ", cards), x + w / 2f, y + 37 * u, 0.8f * u, 0xFFCCCCCC);
    }

    static void render(DrawContext ctx) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!enabled || mc.player == null || mc.options.hudHidden) return;
        Summary s = summary;
        boolean gui = mc.currentScreen instanceof BJScreen;
        if (!gui && s.you.isEmpty() && s.host.isEmpty() && s.unknown == 0) return; // not near a table

        TextRenderer tr = mc.textRenderer;
        float u = uiScale;
        int cx = mc.getWindow().getScaledWidth() / 2;
        int bg = ((int) (opacity * 2.55f)) << 24;
        int y = topOffset;
        int ph = (int) ((showCards ? 46 : 36) * u);
        int gap = (int) (6 * u);

        int pw = (int) (76 * u);
        for (List<String> l : List.of(s.you, s.host))
            pw = Math.max(pw, (int) (tr.getWidth(String.join(" ", l)) * 0.8f * u + 14 * u));

        if (split) {
            int leftX = cx - gap / 2 - pw, rightX = cx + gap / 2;
            if (hostRight) {
                drawPanel(ctx, tr, leftX, y, pw, ph, "YOU", s.you, bg, u);
                drawPanel(ctx, tr, rightX, y, pw, ph, "HOST", s.host, bg, u);
            } else {
                drawPanel(ctx, tr, leftX, y, pw, ph, "HOST", s.host, bg, u);
                drawPanel(ctx, tr, rightX, y, pw, ph, "YOU", s.you, bg, u);
            }
        } else {
            drawPanel(ctx, tr, cx - pw / 2, y, pw, ph, "TOTAL", s.you, bg, u);
        }

        int below = y + ph + (int) (3 * u);
        if (verdict && split && !s.you.isEmpty()) {
            int p = total(s.you), h = total(s.host);
            String v; int c;
            if (p > 21) { v = "BUST"; c = 0xFFFF5555; }
            else if (h > 21) { v = "WIN (host bust)"; c = 0xFF55FF55; }
            else if (p > h) { v = "WIN"; c = 0xFF55FF55; }
            else if (p == h) { v = "LOSE (tie)"; c = 0xFFFF5555; }
            else { v = "LOSE"; c = 0xFFFF5555; }
            int vw = (int) (tr.getWidth(v) * u + 12 * u);
            panel(ctx, cx - vw / 2, below, vw, (int) (13 * u), bg);
            textC(ctx, tr, v, cx, below + 3 * u, u, c);
            below += (int) (16 * u);
        }
        if (s.unknown > 0)
            textC(ctx, tr, s.unknown + " unknown map(s) - open menu to teach", cx, below, 0.8f * u, 0xFFFFAA00);
    }

    // --------------------------------------------------------------- config
    static void load() {
        try {
            if (!Files.exists(CFG)) return;
            JsonObject o = JsonParser.parseString(Files.readString(CFG)).getAsJsonObject();
            if (o.has("cards")) o.getAsJsonObject("cards").entrySet()
                    .forEach(e -> CARDS.put(e.getKey(), e.getValue().getAsString()));
            if (o.has("enabled")) enabled = o.get("enabled").getAsBoolean();
            if (o.has("split")) split = o.get("split").getAsBoolean();
            if (o.has("hostRight")) hostRight = o.get("hostRight").getAsBoolean();
            if (o.has("hand")) useHand = o.get("hand").getAsBoolean();
            if (o.has("verdict")) verdict = o.get("verdict").getAsBoolean();
            if (o.has("showCards")) showCards = o.get("showCards").getAsBoolean();
            if (o.has("uiScale")) uiScale = o.get("uiScale").getAsFloat();
            if (o.has("opacity")) opacity = o.get("opacity").getAsInt();
            if (o.has("topOffset")) topOffset = o.get("topOffset").getAsInt();
            if (o.has("radius")) radius = o.get("radius").getAsInt();
            if (o.has("keyOpen")) keyOpen = o.get("keyOpen").getAsInt();
            if (o.has("keyTable")) keyTable = o.get("keyTable").getAsInt();
            if (o.has("table")) {
                JsonArray a = o.getAsJsonArray("table");
                center = new Vec3d(a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble());
                rx = a.get(3).getAsDouble(); rz = a.get(4).getAsDouble();
            }
        } catch (Exception ignored) {}
    }

    static void save() {
        try {
            JsonObject o = new JsonObject();
            JsonObject c = new JsonObject();
            CARDS.forEach(c::addProperty);
            o.add("cards", c);
            o.addProperty("enabled", enabled);
            o.addProperty("split", split);
            o.addProperty("hostRight", hostRight);
            o.addProperty("hand", useHand);
            o.addProperty("verdict", verdict);
            o.addProperty("showCards", showCards);
            o.addProperty("uiScale", uiScale);
            o.addProperty("opacity", opacity);
            o.addProperty("topOffset", topOffset);
            o.addProperty("radius", radius);
            o.addProperty("keyOpen", keyOpen);
            o.addProperty("keyTable", keyTable);
            if (center != null) {
                JsonArray a = new JsonArray();
                a.add(center.x); a.add(center.y); a.add(center.z); a.add(rx); a.add(rz);
                o.add("table", a);
            }
            Files.writeString(CFG, GSON.toJson(o));
        } catch (Exception ignored) {}
    }
}
