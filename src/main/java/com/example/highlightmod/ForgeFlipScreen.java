package com.example.highlightmod;

import com.google.common.collect.ImmutableMultimap;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ResolvableProfile;

import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Litematica material list look-alike showing Bazaar forge flips. */
public class ForgeFlipScreen extends Screen {

    private static final class Item {
        String id, name, item, skin, model;
        int qty;
    }

    private static final class Recipe {
        String id, name, item, skin, model;
        int count, seconds;
        double coins;
        List<Item> inputs;
    }

    /** buy = what instant buy costs, sell = what instant sell pays. 0 = no orders. */
    private record Price(double buy, double sell) {}

    private record Flip(Recipe recipe, double cost, double profit, double perHour) {}

    /** One line of the list: a flip, or one of its materials (material != null). */
    private record Row(Flip flip, Item material) {}

    private static final double TAX = 0.0125;
    private static final long REFRESH_MS = 60_000;
    private static final int ROW = 18;
    private static final HttpClient HTTP =
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    private static boolean open = false;
    private static List<Recipe> recipes;
    private static final Map<String, ItemStack> stacks = new HashMap<>();
    private static final Set<String> expanded = new HashSet<>();
    private static boolean sellOffer = true;

    private static volatile Map<String, Price> prices = Map.of();
    private static volatile long fetchedAt = 0;
    private static volatile boolean fetching = false;
    private static volatile String error = null;

    private int scroll = 0;

    public ForgeFlipScreen() {
        super(Component.literal("Forge Flips"));
    }

    public static void request() {
        open = true; // opened next tick, after chat has closed
    }

    public static void tick(Minecraft client) {
        if (open) {
            open = false;
            loadRecipes();
            stacks.clear(); // the server resource pack may have changed
            client.gui.setScreen(new ForgeFlipScreen());
        }
        if (client.gui.screen() instanceof ForgeFlipScreen
                && System.currentTimeMillis() - fetchedAt > REFRESH_MS) {
            fetch();
        }
    }

    private static void loadRecipes() {
        if (recipes != null) return;
        try (Reader reader = new InputStreamReader(ForgeFlipScreen.class.getResourceAsStream(
                "/assets/hypixelhighlight/forge.json"), StandardCharsets.UTF_8)) {
            recipes = List.of(new Gson().fromJson(reader, Recipe[].class));
        } catch (Exception e) {
            recipes = List.of();
            error = "Could not read the recipe list";
        }
    }

    private static void fetch() {
        if (fetching) return;
        fetching = true;
        HttpRequest request = HttpRequest.newBuilder(URI.create("https://api.hypixel.net/v2/skyblock/bazaar"))
            .timeout(Duration.ofSeconds(15)).build();
        HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString())
            .thenApply(response -> parse(response.body()))
            .whenComplete((result, failure) -> {
                if (failure == null) {
                    prices = result;
                    error = null;
                } else {
                    error = "Could not load Bazaar prices, retrying in a minute";
                }
                fetchedAt = System.currentTimeMillis();
                fetching = false;
            });
    }

    private static Map<String, Price> parse(String body) {
        JsonObject products = JsonParser.parseString(body).getAsJsonObject().getAsJsonObject("products");
        Map<String, Price> found = new HashMap<>();
        for (var entry : products.entrySet()) {
            JsonObject product = entry.getValue().getAsJsonObject();
            // Hypixel names these from the taker's side: buy_summary holds the sell offers
            found.put(entry.getKey(), new Price(
                best(product.getAsJsonArray("buy_summary")),
                best(product.getAsJsonArray("sell_summary"))));
        }
        return found;
    }

    private static double best(JsonArray orders) {
        return orders.isEmpty() ? 0 : orders.get(0).getAsJsonObject().get("pricePerUnit").getAsDouble();
    }

    private static List<Flip> flips() {
        Map<String, Price> now = prices;
        List<Flip> list = new ArrayList<>();
        next:
        for (Recipe r : recipes) {
            Price out = now.get(r.id);
            if (out == null) continue;
            double unit = sellOffer ? out.buy() : out.sell();
            if (unit <= 0) continue;
            double cost = r.coins;
            for (Item in : r.inputs) {
                Price p = now.get(in.id);
                if (p == null || p.buy() <= 0) continue next;
                cost += p.buy() * in.qty;
            }
            double profit = unit * r.count * (1 - TAX) - cost;
            list.add(new Flip(r, cost, profit, profit * 3600 / Math.max(1, r.seconds)));
        }
        list.sort(Comparator.comparingDouble(Flip::perHour).reversed());
        return list;
    }

    private static List<Row> rows() {
        List<Row> rows = new ArrayList<>();
        for (Flip flip : flips()) {
            rows.add(new Row(flip, null));
            if (expanded.contains(flip.recipe().id)) {
                for (Item in : flip.recipe().inputs) rows.add(new Row(flip, in));
            }
        }
        return rows;
    }

    // Layout
    private int panelWidth() { return Math.min(420, this.width - 16); }
    private int left() { return (this.width - panelWidth()) / 2; }
    private int listTop() { return 44; }
    private int listBottom() { return this.height - 32; }
    private int visibleRows() { return Math.max(1, (listBottom() - listTop()) / ROW); }

    /** Buttons as {x, width}: sell mode, refresh, close. */
    private int[][] buttons() {
        int x = left();
        return new int[][] {{x, 110}, {x + 114, 60}, {x + 178, 60}};
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        int x = left();
        int w = panelWidth();
        int right = x + w;
        int perHourRight = right - 80;

        g.text(this.font, "Forge Flips", x, 12, 0xFFFFFFFF, true);
        String status = error != null ? error
            : prices.isEmpty() ? "Loading Bazaar prices..."
            : "Updated " + (System.currentTimeMillis() - fetchedAt) / 1000 + "s ago";
        g.text(this.font, status, right - this.font.width(status), 12,
            error != null ? 0xFFFF5555 : 0xFFAAAAAA, true);

        g.fill(x, 26, right, listBottom(), 0xC0000000);
        g.outline(x, 26, w, listBottom() - 26, 0xFF999999);
        g.text(this.font, "Item", x + 34, 31, 0xFFFFFFFF, true);
        rightText(g, "Profit/h", perHourRight, 31, 0xFFFFFFFF);
        rightText(g, "Bonus", right - 6, 31, 0xFFFFFFFF);

        List<Row> rows = rows();
        scroll = Math.clamp(scroll, 0, Math.max(0, rows.size() - visibleRows()));
        for (int i = 0; i < visibleRows() && scroll + i < rows.size(); i++) {
            Row row = rows.get(scroll + i);
            int y = listTop() + i * ROW;
            boolean hot = mouseX >= x && mouseX < right && mouseY >= y && mouseY < y + ROW;
            g.fill(x + 1, y, right - 1, y + ROW,
                hot ? 0x60FFFFFF : (scroll + i) % 2 == 0 ? 0x20FFFFFF : 0x10FFFFFF);
            if (row.material() == null) drawFlip(g, row.flip(), x, y, perHourRight, right);
            else drawMaterial(g, row.material(), x, y, right);
        }
        if (rows.isEmpty() && !prices.isEmpty()) {
            g.centeredText(this.font, "No Bazaar forge flips found", this.width / 2, listTop() + 8, 0xFFAAAAAA);
        }

        String[] labels = {sellOffer ? "Sell: offer" : "Sell: instant", "Refresh", "Close"};
        int[][] buttons = buttons();
        int top = this.height - 26;
        for (int i = 0; i < buttons.length; i++) {
            int bx = buttons[i][0];
            int bw = buttons[i][1];
            boolean hot = mouseX >= bx && mouseX < bx + bw && mouseY >= top && mouseY < top + 20;
            g.fill(bx, top, bx + bw, top + 20, hot ? 0xFF707070 : 0xFF404040);
            g.outline(bx, top, bw, 20, hot ? 0xFFFFFFFF : 0xFF999999);
            g.centeredText(this.font, labels[i], bx + bw / 2, top + 6, 0xFFFFFFFF);
        }
    }

    private void drawFlip(GuiGraphicsExtractor g, Flip f, int x, int y, int perHourRight, int right) {
        Recipe r = f.recipe();
        g.item(stack(r.id, r.item, r.skin, r.model), x + 14, y + 1);
        g.text(this.font, expanded.contains(r.id) ? "▼" : "▶", x + 4, y + 5, 0xFFFFFFFF, true);
        String name = r.count > 1 ? r.name + " x" + r.count : r.name;
        g.text(this.font, this.font.plainSubstrByWidth(name, perHourRight - x - 90),
            x + 34, y + 5, 0xFFFFFFFF, true);
        rightText(g, coins(f.perHour()), perHourRight, y + 5, colour(f.perHour()));
        rightText(g, coins(f.profit()), right - 6, y + 5, colour(f.profit()));
    }

    private void drawMaterial(GuiGraphicsExtractor g, Item m, int x, int y, int right) {
        Price p = prices.get(m.id);
        if (p == null) return;
        g.item(stack(m.id, m.item, m.skin, m.model), x + 30, y + 1);
        String price = coins(p.buy()) + " each = " + coins(p.buy() * m.qty);
        int priceWidth = this.font.width(price);
        g.text(this.font, this.font.plainSubstrByWidth(m.qty + "x " + m.name, right - x - 62 - priceWidth),
            x + 50, y + 5, 0xFFDDDDDD, true);
        rightText(g, price, right - 6, y + 5, 0xFFFFFF55);
    }

    private void rightText(GuiGraphicsExtractor g, String text, int right, int y, int argb) {
        g.text(this.font, text, right - this.font.width(text), y, argb, true);
    }

    private static int colour(double value) {
        return value >= 0 ? 0xFF55FF55 : 0xFFFF5555;
    }

    private static String coins(double v) {
        double a = Math.abs(v);
        if (a >= 1e9) return String.format("%.2fB", v / 1e9);
        if (a >= 1e6) return String.format("%.2fM", v / 1e6);
        if (a >= 1e3) return String.format("%.1fk", v / 1e3);
        return String.format("%.1f", v);
    }

    /** Hypixel's own model if its pack is loaded, else the skull skin, else the vanilla item. */
    private static ItemStack stack(String id, String item, String skin, String model) {
        return stacks.computeIfAbsent(id, key -> {
            Identifier custom = model == null ? null : Identifier.tryParse(model);
            boolean hasModel = custom != null && Minecraft.getInstance().getResourceManager()
                .getResource(Identifier.fromNamespaceAndPath(
                    custom.getNamespace(), "items/" + custom.getPath() + ".json"))
                .isPresent();
            String base = item.equals("minecraft:skull") ? "minecraft:player_head" : item;
            Identifier baseId = Identifier.tryParse(base);
            if (baseId == null || !BuiltInRegistries.ITEM.containsKey(baseId)) {
                baseId = Identifier.withDefaultNamespace("paper");
            }
            ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.getValue(baseId));
            if (hasModel) {
                stack.set(DataComponents.ITEM_MODEL, custom);
            } else if (skin != null) {
                stack.set(DataComponents.PROFILE, ResolvableProfile.createResolved(new GameProfile(
                    UUID.nameUUIDFromBytes(skin.getBytes(StandardCharsets.UTF_8)), "forge",
                    new PropertyMap(ImmutableMultimap.of("textures", new Property("textures", skin))))));
            }
            return stack;
        });
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x();
        double my = event.y();
        int top = this.height - 26;
        if (my >= top && my < top + 20) {
            int[][] buttons = buttons();
            for (int i = 0; i < buttons.length; i++) {
                if (mx < buttons[i][0] || mx >= buttons[i][0] + buttons[i][1]) continue;
                if (i == 0) sellOffer = !sellOffer;
                else if (i == 1) fetch();
                else onClose();
            }
            return true;
        }
        if (mx < left() || mx >= left() + panelWidth() || my < listTop()) return true;
        int line = (int) (my - listTop()) / ROW;
        List<Row> rows = rows();
        if (line >= visibleRows() || scroll + line >= rows.size()) return true;
        Row row = rows.get(scroll + line);
        if (row.material() == null) {
            String id = row.flip().recipe().id;
            if (!expanded.remove(id)) expanded.add(id);
        } else if (this.minecraft.getConnection() != null) {
            // Gemstone names start with a symbol the Bazaar search does not want
            String name = row.material().name.replaceFirst("^[^A-Za-z0-9]+", "");
            onClose();
            this.minecraft.getConnection().sendCommand("bz " + name);
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        scroll -= (int) Math.signum(scrollY) * 3; // clamped when drawn
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
