package com.example.chestfinder.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

public class ItemScreen extends Screen {
    private static final int CELL = 20, COLS = 12, TOP = 58;
    private final Consumer<String> onPick;
    private final List<Item> all = new ArrayList<>();
    private final List<String> mods = new ArrayList<>();
    private List<Item> shown = List.of();
    private String query = "";
    private int modIndex, scroll;

    public ItemScreen(Consumer<String> onPick) {
        super(Component.literal("Поиск предмета"));
        this.onPick = onPick;
        for (Item item : BuiltInRegistries.ITEM) {
            if (item != Items.AIR) all.add(item);
        }
        all.sort(Comparator.comparing((Item i) -> name(i)));
        mods.add("все");
        all.stream().map(i -> BuiltInRegistries.ITEM.getKey(i).getNamespace())
                .distinct().sorted().forEach(mods::add);
    }

    private static String name(Item item) {
        return item.getDefaultInstance().getHoverName().getString();
    }

    @Override
    protected void init() {
        int left = width / 2 - COLS * CELL / 2;
        EditBox box = new EditBox(font, left, 10, COLS * CELL, 20, Component.literal("Поиск"));
        box.setValue(query);
        box.setResponder(text -> { query = text; filter(); });
        addRenderableWidget(box);
        setInitialFocus(box);

        addRenderableWidget(Button.builder(Component.literal("Мод: " + mods.get(modIndex)), button -> {
            modIndex = (modIndex + 1) % mods.size();
            button.setMessage(Component.literal("Мод: " + mods.get(modIndex)));
            filter();
        }).bounds(left, 33, COLS * CELL, 20).build());
        filter();
    }

    private void filter() {
        String q = query.toLowerCase();
        shown = all.stream().filter(i -> {
            var id = BuiltInRegistries.ITEM.getKey(i);
            if (modIndex > 0 && !id.getNamespace().equals(mods.get(modIndex))) return false;
            return name(i).toLowerCase().contains(q) || id.toString().contains(q);
        }).toList();
        scroll = 0;
    }

    private int rows() {
        return Math.max(1, (height - TOP - 10) / CELL);
    }

    private Item itemAt(double x, double y) {
        double dx = x - (width / 2 - COLS * CELL / 2), dy = y - TOP;
        if (dx < 0 || dy < 0 || dx >= COLS * CELL || dy >= rows() * CELL) return null;
        int index = (scroll + (int) dy / CELL) * COLS + (int) dx / CELL;
        return index < shown.size() ? shown.get(index) : null;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        int left = width / 2 - COLS * CELL / 2;
        for (int n = 0; n < rows() * COLS && scroll * COLS + n < shown.size(); n++) {
            graphics.item(shown.get(scroll * COLS + n).getDefaultInstance(),
                    left + n % COLS * CELL + 2, TOP + n / COLS * CELL + 2);
        }
        Item hovered = itemAt(mouseX, mouseY);
        if (hovered != null) {
            graphics.setTooltipForNextFrame(Component.literal(
                    name(hovered) + " (" + BuiltInRegistries.ITEM.getKey(hovered) + ")"), mouseX, mouseY);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        Item item = itemAt(event.x(), event.y());
        if (item == null) return super.mouseClicked(event, doubleClick);
        onClose();
        onPick.accept(BuiltInRegistries.ITEM.getKey(item).toString());
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        int max = Math.max(0, (shown.size() + COLS - 1) / COLS - rows());
        scroll = Math.max(0, Math.min(max, scroll - (int) Math.signum(scrollY)));
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
