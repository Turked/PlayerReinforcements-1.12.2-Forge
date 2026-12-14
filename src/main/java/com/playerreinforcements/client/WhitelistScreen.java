package com.playerreinforcements.client;

import com.playerreinforcements.PlayerReinforcements;
import com.playerreinforcements.network.WhitelistRequestMessage;
import com.playerreinforcements.network.WhitelistRequestMessage.Action;
import com.playerreinforcements.network.WhitelistStateMessage;
import com.playerreinforcements.network.WhitelistStateMessage.Entry;
import java.io.IOException;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

@SideOnly(Side.CLIENT)
public final class WhitelistScreen extends GuiScreen {
    private static final int ADD = 1;
    private static final int ROW_HEIGHT = 18;
    private static final int VISIBLE_ROWS = 5;
    private static final int PANEL_HEIGHT = 152;
    private static final int REMOVE_WIDTH = 18;
    private final GuiScreen parent;
    private WhitelistStateMessage state;
    private GuiTextField input;
    private GuiButton addButton;
    private String submitted;
    private int left;
    private int top;
    private int panelWidth;
    private int scroll;
    private int ticks;

    WhitelistScreen(GuiScreen parent) {
        this.parent = parent;
    }

    public static void receive(WhitelistStateMessage state) {
        Minecraft mc = Minecraft.getMinecraft();
        mc.addScheduledTask(() -> {
            if (mc.currentScreen instanceof WhitelistScreen) ((WhitelistScreen) mc.currentScreen).apply(state);
        });
    }

    private void apply(WhitelistStateMessage snapshot) {
        state = snapshot;
        if (snapshot.clearInput && input.getText().equals(submitted)) input.setText("");
        layoutButtons();
    }

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(true);
        panelWidth = Math.min(208, width - 20);
        left = (width - panelWidth) / 2;
        top = (height - PANEL_HEIGHT) / 2;
        String previous = input == null ? "" : input.getText();
        input = new GuiTextField(0, fontRenderer, left + 9, top + 38, panelWidth - 65, 18);
        input.setMaxStringLength(24);
        input.setText(previous);
        input.setFocused(true);
        layoutButtons();
        send(Action.LIST, "");
    }

    private int maxScroll() {
        return state == null ? 0 : Math.max(0, state.grants.size() - VISIBLE_ROWS);
    }

    private void layoutButtons() {
        buttonList.clear();
        addButton = addButton(new GuiButton(ADD, left + panelWidth - 50, top + 37, 42, 20, "Add"));
        addButton.enabled = state != null && !input.getText().trim().isEmpty();
        scroll = Math.min(scroll, maxScroll());
        if (state == null) return;
        int end = Math.min(state.grants.size(), scroll + VISIBLE_ROWS);
        int right = left + panelWidth - (maxScroll() > 0 ? 15 : 8);
        for (int index = scroll; index < end; index++) {
            Entry entry = state.grants.get(index);
            addButton(new RemoveButton(right - REMOVE_WIDTH, rowY(index), entry));
        }
    }

    private int rowY(int index) {
        return top + 59 + (index - scroll) * ROW_HEIGHT;
    }

    private void send(Action action, String argument) {
        if (mc.getConnection() != null) PlayerReinforcements.NETWORK.sendToServer(new WhitelistRequestMessage(action, argument));
    }

    private String completion() {
        String typed = input.getText().trim();
        if (state == null || typed.isEmpty()) return typed;
        String prefix = typed.toLowerCase(Locale.ROOT);
        String match = typed;
        for (String candidate : state.candidates) {
            if (candidate.equalsIgnoreCase(typed)) return candidate;
            if (match.equals(typed) && candidate.toLowerCase(Locale.ROOT).startsWith(prefix)) match = candidate;
        }
        return match;
    }

    private void addPlayer() {
        String name = completion();
        if (state != null && !name.isEmpty()) {
            submitted = input.getText();
            send(Action.ADD, name);
        }
    }

    private void scrollBy(int rows) {
        int next = Math.max(0, Math.min(maxScroll(), scroll + rows));
        if (next != scroll) {
            scroll = next;
            layoutButtons();
        }
    }

    @Override
    public void updateScreen() {
        if (ClientState.getStatus().waiting) {
            mc.displayGuiScreen(new ReinforcementDeathScreen());
            return;
        }
        input.updateCursorCounter();
        addButton.enabled = state != null && !input.getText().trim().isEmpty();
        if (++ticks % 40 == 0) send(Action.LIST, "");
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id == ADD) addPlayer();
        if (button instanceof RemoveButton) send(Action.REMOVE, ((RemoveButton) button).entry.id.toString());
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        int mouseX = Mouse.getEventX() * width / mc.displayWidth;
        int mouseY = height - Mouse.getEventY() * height / mc.displayHeight - 1;
        if (wheel != 0 && mouseX >= left && mouseX < left + panelWidth
                && mouseY >= top + 59 && mouseY < top + PANEL_HEIGHT) {
            scrollBy(wheel < 0 ? 1 : -1);
        }
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int button) throws IOException {
        super.mouseClicked(mouseX, mouseY, button);
        input.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    protected void keyTyped(char character, int key) {
        if (key == Keyboard.KEY_ESCAPE) mc.displayGuiScreen(parent);
        else if (key == Keyboard.KEY_PRIOR) scrollBy(-VISIBLE_ROWS);
        else if (key == Keyboard.KEY_NEXT) scrollBy(VISIBLE_ROWS);
        else if (input.isFocused() && (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER)) addPlayer();
        else if (input.isFocused() && key == Keyboard.KEY_TAB) input.setText(completion());
        else input.textboxKeyTyped(character, key);
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        drawRect(left, top, left + panelWidth, top + PANEL_HEIGHT, 0xED202020);
        drawRect(left + 1, top + 1, left + panelWidth - 1, top + 2, 0xFF545454);
        drawCenteredString(fontRenderer, "Respawn Whitelist", width / 2, top + 9, 0xFFFFFF);
        drawString(fontRenderer, "Allow a player to respawn on you", left + 8, top + 25, 0xCCCCCC);
        input.drawTextBox();
        String typed = input.getText();
        String match = completion();
        if (input.isFocused() && typed.equals(typed.trim()) && input.getCursorPosition() == typed.length()
                && input.getSelectionEnd() == typed.length() && match.length() > typed.length()) {
            int x = left + 13 + fontRenderer.getStringWidth(typed) + 1;
            String suffix = fontRenderer.trimStringToWidth(match.substring(typed.length()),
                    Math.max(0, left + panelWidth - 60 - x));
            drawString(fontRenderer, suffix, x, top + 43, 0x999999);
        }
        if (state == null || state.grants.isEmpty()) {
            drawString(fontRenderer, state == null ? "Loading..." : "Your whitelist is empty", left + 8, top + 65, 0xAAAAAA);
        } else {
            int right = left + panelWidth - (maxScroll() > 0 ? 15 : 8);
            for (int index = scroll; index < Math.min(state.grants.size(), scroll + VISIBLE_ROWS); index++) {
                Entry entry = state.grants.get(index);
                int y = rowY(index);
                drawRect(left + 8, y, right - REMOVE_WIDTH - 3, y + 16, 0xFF323232);
                drawString(fontRenderer, fontRenderer.trimStringToWidth(entry.name, right - left - REMOVE_WIDTH - 16),
                        left + 12, y + 4, entry.online ? 0xFFFFFF : 0xAAAAAA);
            }
            if (maxScroll() > 0) {
                int x = left + panelWidth - 12;
                int track = VISIBLE_ROWS * ROW_HEIGHT - 2;
                int thumb = Math.max(8, track * VISIBLE_ROWS / state.grants.size());
                int y = top + 59 + (track - thumb) * scroll / maxScroll();
                drawRect(x, top + 59, x + 4, top + 59 + track, 0xFF171717);
                drawRect(x, y, x + 4, y + thumb, 0xFF999999);
            }
        }
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    private static final class RemoveButton extends GuiButton {
        final Entry entry;

        RemoveButton(int x, int y, Entry entry) {
            super(2, x, y, REMOVE_WIDTH, 16, "");
            this.entry = entry;
        }

        @Override
        public void drawButton(Minecraft mc, int mouseX, int mouseY, float partialTicks) {
            super.drawButton(mc, mouseX, mouseY, partialTicks);
            if (!visible) return;
            int color = hovered ? 0xFFFFC7B8 : 0xFFE4E4E4;
            int iconX = x + 5;
            int iconY = y + 3;
            drawRect(iconX + 2, iconY, iconX + 6, iconY + 1, color);
            drawRect(iconX, iconY + 1, iconX + 8, iconY + 3, color);
            drawRect(iconX + 1, iconY + 4, iconX + 2, iconY + 9, color);
            drawRect(iconX + 6, iconY + 4, iconX + 7, iconY + 9, color);
            drawRect(iconX + 1, iconY + 9, iconX + 7, iconY + 10, color);
        }
    }
}
