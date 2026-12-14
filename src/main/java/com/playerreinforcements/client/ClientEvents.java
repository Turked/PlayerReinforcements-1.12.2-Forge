package com.playerreinforcements.client;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiChat;
import net.minecraft.client.gui.GuiGameOver;
import net.minecraft.client.gui.GuiIngameMenu;
import net.minecraftforge.client.event.GuiOpenEvent;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.network.FMLNetworkEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public final class ClientEvents {
    private static final int OPEN_TO_LAN = 7;
    private static final int MENU_BUTTON_GAP = 4;
    private final DeathScreenTutorialToasts tutorialToasts = new DeathScreenTutorialToasts();

    @SubscribeEvent
    public void onGuiOpen(GuiOpenEvent event) {
        if (event.getGui() instanceof GuiGameOver && ClientState.isServerActive()
                && ClientState.getStatus().waiting) {
            event.setGui(new ReinforcementDeathScreen((GuiGameOver) event.getGui()));
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onChatOpen(GuiOpenEvent event) {
        if (!(event.getGui() instanceof GuiChat) || !ClientState.isServerActive()) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (ClientState.getStatus().waiting || mc.currentScreen instanceof GuiGameOver
                || mc.currentScreen instanceof ReinforcementDeathScreen) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onMenuInit(GuiScreenEvent.InitGuiEvent.Post event) {
        if (!(event.getGui() instanceof GuiIngameMenu)) return;
        boolean minigames = MinigamesScreen.isAvailable();
        boolean whitelist = ClientState.isServerActive() && !ClientState.getStatus().waiting;
        if (!minigames && !whitelist) return;
        List<GuiButton> buttons = event.getButtonList();
        for (int i = 0; i < buttons.size(); i++) {
            GuiButton lan = buttons.get(i);
            if (lan.id != OPEN_TO_LAN || !lan.visible) continue;
            int remaining = lan.getButtonWidth();
            int columns = 1 + (minigames ? 1 : 0) + (whitelist ? 1 : 0);
            int buttonWidth = (remaining - MENU_BUTTON_GAP * (columns - 1)) / columns;
            lan.setWidth(buttonWidth);
            int x = lan.x + buttonWidth + MENU_BUTTON_GAP;
            remaining -= buttonWidth + MENU_BUTTON_GAP;
            if (minigames) {
                int gameWidth = whitelist ? buttonWidth : remaining;
                buttons.add(++i, new MenuButton(x, lan.y, gameWidth, lan.height, false));
                x += gameWidth + MENU_BUTTON_GAP;
                remaining -= gameWidth + MENU_BUTTON_GAP;
            }
            if (whitelist) buttons.add(i + 1, new MenuButton(x, lan.y, remaining, lan.height, true));
            return;
        }
    }

    @SubscribeEvent
    public void onMenuAction(GuiScreenEvent.ActionPerformedEvent.Pre event) {
        if (!(event.getGui() instanceof GuiIngameMenu) || !(event.getButton() instanceof MenuButton)) return;
        event.setCanceled(true);
        MenuButton button = (MenuButton) event.getButton();
        Minecraft mc = Minecraft.getMinecraft();
        if (button.whitelist ? !ClientState.isServerActive() || ClientState.getStatus().waiting
                : !MinigamesScreen.isAvailable()) return;
        button.playPressSound(mc.getSoundHandler());
        mc.displayGuiScreen(button.whitelist ? new WhitelistScreen(event.getGui()) : new MinigamesScreen(event.getGui()));
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            ClientState.tick();
        }
    }

    @SubscribeEvent
    public void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            tutorialToasts.beforeRender(Minecraft.getMinecraft());
        }
    }

    @SubscribeEvent
    public void onPlaySound(PlaySoundEvent event) {
        Minecraft mc = Minecraft.getMinecraft();
        if ((mc.currentScreen instanceof ReinforcementDeathScreen
                && ((ReinforcementDeathScreen) mc.currentScreen).replacesVanillaMusic(event.getSound()))
                || (mc.currentScreen instanceof MinigamesScreen
                && ((MinigamesScreen) mc.currentScreen).replacesVanillaMusic(event.getSound()))) {
            event.setResultSound(null);
        }
    }

    @SubscribeEvent
    public void onDisconnected(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        Minecraft.getMinecraft().addScheduledTask(ClientState::reset);
    }

    @SubscribeEvent
    public void onConnected(FMLNetworkEvent.ClientConnectedToServerEvent event) {
        Minecraft.getMinecraft().addScheduledTask(ClientState::reset);
    }

    private static final class MenuButton extends GuiButton {
        private final boolean whitelist;

        private MenuButton(int x, int y, int width, int height, boolean whitelist) {
            super(-1, x, y, width, height, whitelist ? "Whitelist" : MinigamesScreen.title());
            this.whitelist = whitelist;
        }
    }
}
