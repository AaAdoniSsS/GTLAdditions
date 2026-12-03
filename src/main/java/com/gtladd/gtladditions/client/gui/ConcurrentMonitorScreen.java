package com.gtladd.gtladditions.client.gui;

import org.gtlcore.gtlcore.client.monitor.MachineMonitorClient;
import org.gtlcore.gtlcore.client.monitor.MachineMonitorView;
import org.gtlcore.gtlcore.integration.monitor.MachineMonitorPackets;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import com.gtladd.gtladditions.client.monitor.ConcurrentMonitorView;

public class ConcurrentMonitorScreen extends Screen {

    private static final int VIEW_TOP = 8;
    private final BlockPos master;
    private int scroll;
    private int requestedPage = -1;

    public ConcurrentMonitorScreen(BlockPos master) {
        super(Component.translatable("gtladditions.monitor.screen.title"));
        this.master = master;
    }

    @Override
    protected void init() {
        int y = this.height - 27;
        this.addRenderableWidget(Button.builder(Component.translatable("monitor.gtlcore.machine.unlink"), button -> {
            MachineMonitorPackets.action(this.master, 0, true);
            this.onClose();
        }).bounds(this.width / 2 - 94, y, 90, 20).build());
        this.addRenderableWidget(Button.builder(Component.translatable("monitor.gtlcore.machine.close"),
                button -> this.onClose())
                .bounds(this.width / 2 + 4, y, 90, 20).build());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        var display = MachineMonitorClient.display(this.master);
        if (display != null) {
            float scale = Math.min((this.width - 20) / MachineMonitorView.WIDTH, (this.height - 45) / MachineMonitorView.HEIGHT);
            var pose = graphics.pose();
            pose.pushPose();
            pose.translate((this.width - MachineMonitorView.WIDTH * scale) / 2, VIEW_TOP, 0);
            pose.scale(scale, scale, 1);
            ConcurrentMonitorView.draw(new MachineMonitorView.GuiCanvas(graphics), display.state,
                    this.scroll % ConcurrentMonitorView.PAGE_ROWS);
            pose.popPose();
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        var display = MachineMonitorClient.display(this.master);
        int max = 0;
        if (display != null) {
            max = Math.max(0, display.state.getInt("total") - 1);
        }
        this.scroll = Math.clamp(this.scroll - (int) Math.signum(delta), 0, max);
        int page = this.scroll / ConcurrentMonitorView.PAGE_ROWS;
        if (page != this.requestedPage) {
            this.requestedPage = page;
            MachineMonitorPackets.concurrentPage(this.master, page);
        }
        return true;
    }

    @Override
    public void tick() {
        if (this.minecraft == null || this.minecraft.player == null || MachineMonitorClient.display(this.master) == null) {
            this.onClose();
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
