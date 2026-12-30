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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.GZIPInputStream;

/**
 * Crafting flips made from what the player already owns, weighed against demand.
 * Item sales data for the Auction House comes from SkyCofl (https://sky.coflnet.com/data).
 */
public class CraftFlipScreen extends Screen {

    private static final class Info {
        String name, item, skin, model;
    }

    private static final class Recipe {
        String id, req;
        int count;
        Map<String, Integer> in;
    }

    private static final class Data {
        Map<String, Info> items;
        List<Recipe> recipes;
        Set<String> vanilla = Set.of(); // never listed, but still usable as materials
    }

    /** buy/sell: instant buy cost and instant sell payout. The last two are items per day. */
    private record Price(double buy, double sell, double boughtPerDay, double soldPerDay) {}

    /** perDay is -1 while unknown. */
    private record Sales(double perDay, long at) {}

    /** What one craft takes from the stash and what still has to be bought. */
    private record Plan(Map<String, Long> used, Map<String, Long> buy, Map<String, Long> left) {
        Plan copy() {
            return new Plan(new LinkedHashMap<>(used), new LinkedHashMap<>(buy), new HashMap<>(left));
        }
    }

    private record Flip(Recipe recipe, Plan plan, long crafts, double sale, double cost,
                        double gain, double margin, double perDay, double gainPerDay) {}

    /** A line of the list: a flip, one of its materials, or (both others null) its summary. */
    private record Row(Flip flip, String material, boolean summary) {}

    private static final double TAX = 0.0125;
    private static final double MARKET_SHARE = 0.10; // share of daily sales you can expect to get
    private static final long REFRESH_MS = 60_000;
    private static final long SALES_MS = 30 * 60_000;
    private static final int ROW = 18;
    private static final HttpClient HTTP =
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    private static boolean open = false;
    private static Data data;
    private static final Map<String, List<Recipe>> byOutput = new HashMap<>();
    private static final Map<String, ItemStack> stacks = new HashMap<>();
    private static final Set<String> expanded = new HashSet<>();
    private static boolean mostlyMine = true; // at least half the material value is yours

    private static volatile Map<String, Price> prices = Map.of();
    private static volatile long fetchedAt = 0;
    private static volatile boolean fetching = false;
    private static volatile String error = null;
    private static volatile Map<String, Double> bins = Map.of();
    private static volatile boolean fetchingBins = false;
    private static volatile String binError = null;
    private static final Map<String, Sales> sales = new ConcurrentHashMap<>();
    private static volatile boolean fetchingSales = false;
    private static volatile long salesNotBefore = 0;

    // Column sorting: 0 margin, 1 gain, 2 sold/day, 3 gain/day
    private static final String[] COLUMNS = {"Margin", "Gain", "Sold/day", "Gain/day"};
    private static int sortColumn = 3;
    private static boolean lowestFirst = false;

    private List<Flip> flips = List.of();
    private long computedAt = 0;
    private int scroll = 0;

    public CraftFlipScreen() {
        super(Component.literal("Craft Flips"));
    }

    public static void request() {
        open = true; // opened next tick, after chat has closed
    }

    public static void tick(Minecraft client) {
        if (open) {
            open = false;
            loadRecipes();
            stacks.clear(); // the server resource pack may have changed
            client.gui.setScreen(new CraftFlipScreen());
        }
        if (client.gui.screen() instanceof CraftFlipScreen screen) {
            long now = System.currentTimeMillis();
            if (now - fetchedAt > REFRESH_MS) fetch();
            screen.fetchNextSales(now);
        }
    }

    static void loadRecipes() {
        if (data != null) return;
        try (Reader reader = new InputStreamReader(CraftFlipScreen.class.getResourceAsStream(
                "/assets/hypixelhighlight/craft.json"), StandardCharsets.UTF_8)) {
            data = new Gson().fromJson(reader, Data.class);
        } catch (Exception e) {
            data = new Data();
            data.items = Map.of();
            data.recipes = List.of();
            error = "Could not read the recipe list";
        }
        for (Recipe r : data.recipes) byOutput.computeIfAbsent(r.id, k -> new ArrayList<>()).add(r);
        data.items.forEach((id, info) -> Stash.idsByName.put(info.name.toLowerCase(Locale.ROOT), id));
    }

    /** AH sales per day, one item a second to stay inside SkyCofl's rate limit. */
    private void fetchNextSales(long now) {
        if (fetchingSales || now < salesNotBefore) return;
        for (Flip f : flips) {
            String id = f.recipe().id;
            if (prices.containsKey(id) || id.contains(";") || id.contains(":")) continue;
            Sales known = sales.get(id);
            if (known != null && now - known.at() < SALES_MS) continue;
            fetchingSales = true;
            salesNotBefore = now + 1100;
            HTTP.sendAsync(get("https://sky.coflnet.com/api/item/price/" + id + "/analysis?days=7"),
                    HttpResponse.BodyHandlers.ofString())
                .whenComplete((response, failure) -> {
                    double perDay = -1;
                    try {
                        if (failure == null && response.statusCode() == 429) {
                            salesNotBefore = System.currentTimeMillis() + 60_000;
                            return; // ask again later
                        }
                        if (failure == null && response.statusCode() == 200) {
                            for (var e : JsonParser.parseString(response.body()).getAsJsonObject().entrySet()) {
                                if (e.getKey().equalsIgnoreCase("salesPerDay")) perDay = e.getValue().getAsDouble();
                            }
                        }
                        sales.put(id, new Sales(perDay, System.currentTimeMillis()));
                    } catch (RuntimeException e) {
                        sales.put(id, new Sales(-1, System.currentTimeMillis()));
                    } finally {
                        fetchingSales = false;
                    }
                });
            return;
        }
    }

    private static HttpRequest get(String url) {
        return HttpRequest.newBuilder(URI.create(url))
            .header("User-Agent", "hypixel-highlight")
            .timeout(Duration.ofSeconds(15)).build();
    }

    private static void fetchBins() {
        if (fetchingBins) return;
        fetchingBins = true;
        HTTP.sendAsync(get("https://api.eliteskyblock.com/resources/auctions/neu?mode=smooth"), HttpResponse.BodyHandlers.ofByteArray())
            .thenApply(response -> {
                if (response.statusCode() != 200) throw new IllegalStateException("HTTP " + response.statusCode());
                return parseBins(response.body());
            })
            .whenComplete((result, failure) -> {
                if (failure == null) {
                    bins = result; // keep the old prices if it failed
                    binError = null;
                } else {
                    Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                    binError = cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName();
                }
                fetchingBins = false;
            });
    }

    private static Map<String, Double> parseBins(byte[] body) {
        try {
            boolean gzipped = body.length > 2 && body[0] == (byte) 0x1f && body[1] == (byte) 0x8b;
            var stream = new ByteArrayInputStream(body);
            String json = new String((gzipped ? new GZIPInputStream(stream) : stream).readAllBytes(),
                StandardCharsets.UTF_8);
            Map<String, Double> found = new HashMap<>();
            for (var entry : JsonParser.parseString(json).getAsJsonObject().entrySet()) {
                found.put(entry.getKey(), entry.getValue().getAsDouble());
            }
            return found;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void fetch() {
        fetchBins();
        if (fetching) return;
        fetching = true;
        HTTP.sendAsync(get("https://api.hypixel.net/v2/skyblock/bazaar"), HttpResponse.BodyHandlers.ofString())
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
            JsonObject quick = product.getAsJsonObject("quick_status");
            found.put(entry.getKey(), new Price(
                best(product.getAsJsonArray("buy_summary")),
                best(product.getAsJsonArray("sell_summary")),
                quick.get("buyMovingWeek").getAsDouble() / 7,
                quick.get("sellMovingWeek").getAsDouble() / 7));
        }
        return found;
    }

    private static double best(JsonArray orders) {
        return orders.isEmpty() ? 0 : orders.get(0).getAsJsonObject().get("pricePerUnit").getAsDouble();
    }

    private static double bin(String id) {
        return bins.getOrDefault(id.replace(':', '-'), 0.0);
    }

    /** What one of this costs: Bazaar instant buy, else lowest BIN. 0 = no price. */
    private static double buyPrice(String id) {
        Price p = prices.get(id);
        return p != null ? p.buy() : bin(id);
    }

    /** Coins received for selling one BIN, after the listing fee and the claim tax. */
    private static double afterAuctionFees(double price) {
        double listing = price > 100_000_000 ? 0.025 : price >= 10_000_000 ? 0.02 : 0.01;
        double claimed = price > 1_000_000 ? Math.max(1_000_000, price * 0.99) : price;
        return claimed - price * listing;
    }

    private static boolean sellable(String id) {
        return prices.containsKey(id) || bin(id) > 0;
    }

    /** Coins you get for selling one: Bazaar sell offer or a BIN at the lowest, after fees. */
    private static double sellPrice(String id) {
        Price p = prices.get(id);
        if (p != null) return p.buy() * (1 - TAX);
        double price = bin(id);
        return price <= 0 ? 0 : afterAuctionFees(price);
    }

    private static double buyCost(Map<String, Long> buy) {
        double total = 0;
        for (var e : buy.entrySet()) total += buyPrice(e.getKey()) * e.getValue();
        return total;
    }

    private static boolean usesStash(String id, Map<String, Long> left, Set<String> path) {
        if (!path.add(id)) return false;
        try {
            for (Recipe r : byOutput.getOrDefault(id, List.of())) {
                for (String in : r.in.keySet()) {
                    if (left.getOrDefault(in, 0L) > 0 || usesStash(in, left, path)) return true;
                }
            }
            return false;
        } finally {
            path.remove(id);
        }
    }

    /**
     * Gets qty of an item: from the stash first, then by crafting it from stash materials
     * if that needs no more coins than buying it, else by buying it. Null if impossible.
     */
    private static Plan obtain(String id, long qty, Plan plan, Set<String> path) {
        long take = Math.min(qty, plan.left().getOrDefault(id, 0L));
        if (take > 0) {
            plan.left().merge(id, -take, Long::sum);
            plan.used().merge(id, take, Long::sum);
            qty -= take;
        }
        if (qty == 0) return plan;

        Plan crafted = null;
        if (path.size() < 5 && !path.contains(id) && usesStash(id, plan.left(), new HashSet<>(path))) {
            path.add(id);
            for (Recipe r : byOutput.getOrDefault(id, List.of())) {
                Plan attempt = plan.copy();
                long times = (qty + r.count - 1) / r.count;
                for (var in : r.in.entrySet()) {
                    attempt = obtain(in.getKey(), in.getValue() * times, attempt, path);
                    if (attempt == null) break;
                }
                if (attempt != null) {
                    crafted = attempt;
                    break;
                }
            }
            path.remove(id);
        }

        double price = buyPrice(id);
        if (crafted != null && (price <= 0 || buyCost(crafted.buy()) <= buyCost(plan.buy()) + price * qty)) {
            return crafted;
        }
        if (price <= 0) return null;
        plan.buy().merge(id, qty, Long::sum);
        return plan;
    }

    private List<Flip> compute() {
        List<Flip> list = new ArrayList<>();
        if (prices.isEmpty()) return list;
        Map<String, Long> stash = Stash.totals(this.minecraft);
        next:
        for (Recipe r : data.recipes) {
            if (data.vanilla.contains(r.id) || !sellable(r.id)) continue;
            Plan plan = new Plan(new LinkedHashMap<>(), new LinkedHashMap<>(), new HashMap<>(stash));
            Set<String> path = new HashSet<>();
            path.add(r.id);
            for (var in : r.in.entrySet()) {
                plan = obtain(in.getKey(), in.getValue(), plan, path);
                if (plan == null) continue next;
            }
            if (plan.used().isEmpty()) continue;

            double buy = buyCost(plan.buy());
            double yours = 0;      // what your materials would sell for as they are
            double yoursToBuy = 0; // and what they would cost to buy
            for (var e : plan.used().entrySet()) {
                yours += sellPrice(e.getKey()) * e.getValue();
                yoursToBuy += buyPrice(e.getKey()) * e.getValue();
            }
            if (mostlyMine && yoursToBuy < buy) continue;

            double sale = sellPrice(r.id) * r.count;
            double cost = yours + buy;
            double gain = sale - cost;
            if (gain <= 0 || cost <= 0) continue;

            long crafts = Long.MAX_VALUE;
            for (var e : plan.used().entrySet()) {
                crafts = Math.min(crafts, stash.getOrDefault(e.getKey(), 0L) / e.getValue());
            }
            crafts = Math.max(1, crafts);

            Price p = prices.get(r.id);
            Sales s = sales.get(r.id);
            double perDay = p != null ? p.boughtPerDay() : s != null ? s.perDay() : -1;
            double gainPerDay = perDay < 0 ? 0
                : gain * Math.min(crafts, perDay * MARKET_SHARE / r.count);
            list.add(new Flip(r, plan, crafts, sale, cost, gain, gain / sale, perDay, gainPerDay));
        }
        Comparator<Double> order = lowestFirst ? Comparator.naturalOrder() : Comparator.reverseOrder();
        list.sort(Comparator.<Flip, Boolean>comparing(f -> unknown(f, sortColumn)) // "?" always last
            .thenComparing(f -> value(f, sortColumn), order));
        return list;
    }

    private static boolean unknown(Flip f, int column) {
        return column >= 2 && f.perDay() < 0;
    }

    private static double value(Flip f, int column) {
        return switch (column) {
            case 0 -> f.margin();
            case 1 -> f.gain();
            case 2 -> f.perDay();
            default -> f.gainPerDay();
        };
    }

    /** Right edge of each sortable column. */
    private int[] columnRights() {
        int right = left() + panelWidth();
        return new int[] {right - 168, right - 112, right - 60, right - 6};
    }

    private List<Row> rows() {
        List<Row> rows = new ArrayList<>();
        for (Flip flip : flips) {
            rows.add(new Row(flip, null, false));
            if (!expanded.contains(flip.recipe().id)) continue;
            rows.add(new Row(flip, null, true));
            Set<String> ids = new java.util.LinkedHashSet<>(flip.plan().used().keySet());
            ids.addAll(flip.plan().buy().keySet());
            for (String id : ids) rows.add(new Row(flip, id, false));
        }
        return rows;
    }

    private static String name(String id) {
        Info info = data.items.get(id);
        return info == null ? id : info.name;
    }

    private ItemStack icon(String id) {
        Info info = data.items.get(id);
        return info == null ? stack(id, "minecraft:paper", null, null)
            : stack(id, info.item, info.skin, info.model);
    }

    // Layout
    private int panelWidth() { return Math.min(500, this.width - 16); }
    private int left() { return (this.width - panelWidth()) / 2; }
    private int listTop() { return 44; }
    private int listBottom() { return this.height - 44; }
    private int visibleRows() { return Math.max(1, (listBottom() - listTop()) / ROW); }

    /** Buttons as {x, width}: stash filter, refresh, close. */
    private int[][] buttons() {
        int x = left();
        return new int[][] {{x, 110}, {x + 114, 55}, {x + 173, 45}};
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        if (System.currentTimeMillis() - computedAt > 500) {
            flips = compute();
            computedAt = System.currentTimeMillis();
        }
        int x = left();
        int w = panelWidth();
        int right = x + w;
        int[] columns = columnRights();
        int marginRight = columns[0];
        int gainRight = columns[1];
        int soldRight = columns[2];

        g.text(this.font, "Craft Flips", x, 12, 0xFFFFFFFF, true);
        String status = error != null ? error
            : prices.isEmpty() ? "Loading Bazaar prices..."
            : binError != null && bins.isEmpty() ? "No AH prices: " + this.font.plainSubstrByWidth(binError, 160)
            : Stash.remembered() + " storages remembered, " + bins.size() + " AH prices";
        g.text(this.font, status, right - this.font.width(status), 12,
            error != null ? 0xFFFF5555 : 0xFFAAAAAA, true);

        g.fill(x, 26, right, listBottom(), 0xC0000000);
        g.outline(x, 26, w, listBottom() - 26, 0xFF999999);
        g.text(this.font, "Craft", x + 34, 31, 0xFFFFFFFF, true);
        for (int i = 0; i < COLUMNS.length; i++) {
            boolean hot = columnAt(mouseX, mouseY) == i;
            String label = (i == sortColumn ? (lowestFirst ? "▲" : "▼") : "") + COLUMNS[i];
            rightText(g, label, columns[i], 31, i == sortColumn ? 0xFFFFFF55 : hot ? 0xFFFFFFFF : 0xFFAAAAAA);
        }

        List<Row> rows = rows();
        scroll = Math.clamp(scroll, 0, Math.max(0, rows.size() - visibleRows()));
        for (int i = 0; i < visibleRows() && scroll + i < rows.size(); i++) {
            Row row = rows.get(scroll + i);
            Flip f = row.flip();
            Recipe r = f.recipe();
            int y = listTop() + i * ROW;
            boolean hot = mouseX >= x && mouseX < right && mouseY >= y && mouseY < y + ROW;
            g.fill(x + 1, y, right - 1, y + ROW,
                hot ? 0x60FFFFFF : (scroll + i) % 2 == 0 ? 0x20FFFFFF : 0x10FFFFFF);
            if (row.summary()) {
                String text = "Sells " + coins(f.sale()) + ", costs " + coins(f.cost())
                    + (r.req.isEmpty() ? "" : " | " + r.req);
                g.text(this.font, this.font.plainSubstrByWidth(text, w - 40), x + 30, y + 5, 0xFFAAAAAA, true);
            } else if (row.material() != null) {
                drawMaterial(g, f, row.material(), x, y, right);
            } else {
                g.item(icon(r.id), x + 14, y + 1);
                g.text(this.font, expanded.contains(r.id) ? "▼" : "▶", x + 4, y + 5, 0xFFFFFFFF, true);
                String label = (prices.containsKey(r.id) ? "" : "[AH] ") + name(r.id) + " x" + f.crafts() * r.count;
                g.text(this.font, this.font.plainSubstrByWidth(label, marginRight - x - 80),
                    x + 34, y + 5, 0xFFFFFFFF, true);
                // Margin: how much of the sale price is extra profit, never above 100%
                double m = f.margin() * 100;
                rightText(g, Math.round(m) + "%", marginRight, y + 5,
                    m >= 30 ? 0xFF55FF55 : m >= 10 ? 0xFFFFFF55 : 0xFFFF5555);
                rightText(g, coins(f.gain()), gainRight, y + 5, 0xFF55FF55);
                boolean bazaar = prices.containsKey(r.id);
                double high = bazaar ? 1000 : 20;
                double ok = bazaar ? 100 : 5;
                double d = f.perDay();
                rightText(g, d < 0 ? "?" : coins(d), soldRight, y + 5,
                    d < 0 ? 0xFFAAAAAA : d >= high ? 0xFF55FF55 : d >= ok ? 0xFFFFFF55 : 0xFFFF5555);
                rightText(g, d < 0 ? "?" : coins(f.gainPerDay()), right - 6, y + 5, 0xFF55FF55);
            }
        }
        if (rows.isEmpty() && !prices.isEmpty()) {
            g.centeredText(this.font, "Nothing to craft yet. Open your sacks and backpacks first.",
                this.width / 2, listTop() + 8, 0xFFAAAAAA);
        }

        g.text(this.font, "AH sales data: SkyCofl (sky.coflnet.com/data)", x, listBottom() + 4, 0xFF777777, true);
        String[] labels = {mostlyMine ? "Mostly mine: ON" : "Mostly mine: OFF", "Refresh", "Close"};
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

    /** Which column header is under the mouse, or -1. */
    private int columnAt(double mx, double my) {
        if (my < 26 || my >= listTop()) return -1;
        int[] rights = columnRights();
        int from = rights[0] - 52;
        for (int i = 0; i < rights.length; i++) {
            if (mx >= from && mx < rights[i] + 3) return i;
            from = rights[i] + 3;
        }
        return -1;
    }

    /** Amounts are for one craft. */
    private void drawMaterial(GuiGraphicsExtractor g, Flip f, String id, int x, int y, int right) {
        long have = f.plan().used().getOrDefault(id, 0L);
        long buy = f.plan().buy().getOrDefault(id, 0L);
        g.item(icon(id), x + 30, y + 1);
        String note = buy == 0 ? "you have it"
            : "buy " + buy + " for " + coins(buyPrice(id) * buy);
        int noteWidth = this.font.width(note);
        g.text(this.font, this.font.plainSubstrByWidth((have + buy) + "x " + name(id), right - x - 62 - noteWidth),
            x + 50, y + 5, 0xFFDDDDDD, true);
        rightText(g, note, right - 6, y + 5, buy == 0 ? 0xFF55FF55 : 0xFFFFFF55);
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
                if (i == 0) mostlyMine = !mostlyMine;
                else if (i == 1) fetch();
                else onClose();
                computedAt = 0;
            }
            return true;
        }
        int column = columnAt(mx, my);
        if (column >= 0) { // click again to flip between highest and lowest first
            lowestFirst = column == sortColumn && !lowestFirst;
            sortColumn = column;
            scroll = 0;
            computedAt = 0;
            return true;
        }
        if (mx < left() || mx >= left() + panelWidth() || my < listTop()) return true;
        int line = (int) (my - listTop()) / ROW;
        List<Row> rows = rows();
        if (line >= visibleRows() || scroll + line >= rows.size()) return true;
        Row row = rows.get(scroll + line);
        String id = row.material();
        if (id == null) {
            String flip = row.flip().recipe().id;
            if (!expanded.remove(flip)) expanded.add(flip);
        } else if (row.flip().plan().buy().containsKey(id) && this.minecraft.getConnection() != null) {
            // Gemstone names start with a symbol the search does not want
            String search = name(id).replaceFirst("^[^A-Za-z0-9]+", "");
            String command = prices.containsKey(id) ? "bz " : "ahs ";
            onClose();
            this.minecraft.getConnection().sendCommand(command + search);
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
