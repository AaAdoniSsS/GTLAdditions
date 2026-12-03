package com.gtladd.gtladditions.client.monitor;

import org.gtlcore.gtlcore.client.monitor.MachineMonitorView;
import org.gtlcore.gtlcore.utils.NumberUtils;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.List;
import java.util.Locale;

/**
 * 并发引擎的多批次布局，与 core 的 {@link MachineMonitorView} 共用同一张 300×230 画布。
 * 顶栏 7..293×7..37；批次块 7..293，块高 22 + 行数*9，块内标题 y+2、分栏标签 y+12、条目 y+21 起。
 */
public final class ConcurrentMonitorView {

    private static final float WIDTH = MachineMonitorView.WIDTH;
    private static final float HEIGHT = MachineMonitorView.HEIGHT;
    private static final float INSET = 7;
    private static final float HEADER = 44;
    private static final float GAP = 4;
    private static final float LINE = 9;
    private static final int MAX_LINES = 2;

    public static final int PAGE_ROWS = 8;
    // 11 是文字左边距，6 是两列之间的空隙；每列 136。
    private static final float COLUMN = (WIDTH - 22 - 6) / 2;
    private static final DecimalFormat SECONDS = new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(Locale.US));

    private static final int BORDER = 0x2D3035;
    private static final int BASE = 0x0B0C0E;
    private static final int PANEL = 0x17191C;
    private static final int GREEN = 0x5FD07E;
    private static final int TEXT = 0xE0E2E6;
    private static final int MUTED = 0x90969F;

    private ConcurrentMonitorView() {}

    public static void draw(MachineMonitorView.Canvas canvas, CompoundTag state) {
        draw(canvas, state, 0);
    }

    public static void draw(MachineMonitorView.Canvas canvas, CompoundTag state, int scroll) {
        canvas.rect(0, 0, WIDTH, HEIGHT, BORDER, MachineMonitorView.Layer.FRAME);
        canvas.rect(2, 2, WIDTH - 4, HEIGHT - 4, BASE, MachineMonitorView.Layer.BACKGROUND);
        canvas.rect(INSET, INSET, WIDTH - INSET * 2, HEADER - INSET * 2, PANEL, MachineMonitorView.Layer.PANEL);

        String status = state.getString("Status");
        canvas.fitted(machineName(state), 11, 10, TEXT, (int) (WIDTH - 22), false);
        canvas.fitted(location(state), 11, 20, MUTED, (int) (WIDTH - 22), false);
        canvas.text(Component.translatable("gtladditions.monitor.view.status",
                Component.translatable("monitor.gtlcore.machine.state." + status)), 11, 31, GREEN, 150);
        canvas.fitted(Component.translatable("gtladditions.monitor.view.threads", state.getInt("total")),
                WIDTH - 11, 31, GREEN, 120, true);

        ListTag rows = state.getList("rows", Tag.TAG_COMPOUND);
        if (rows.isEmpty()) {
            canvas.fitted(Component.translatable("gtladditions.monitor.view.empty"), 11, HEIGHT / 2f - 4, MUTED, (int) (WIDTH - 22), false);
            return;
        }
        int start = Math.clamp(scroll, 0, Math.max(0, rows.size() - 1));
        float y = HEADER + GAP;
        for (int i = start; i < rows.size(); i++) {
            CompoundTag row = rows.getCompound(i);
            float blockHeight = blockHeight(row);
            if (y + blockHeight > HEIGHT - INSET) {
                break;
            }
            block(canvas, row, i, y);
            y += blockHeight + GAP;
        }
        int total = Math.max(rows.size(), state.getInt("total"));
        if (total > rows.size()) {
            float top = HEADER + GAP;
            float track = HEIGHT - top - INSET;
            float bar = Math.max(8, track * rows.size() / total);
            int page = Math.max(0, state.getInt("ConcurrentPage"));
            float offset = (page * (float) rows.size() + start) / Math.max(1, total - rows.size());
            float barY = top + (track - bar) * Math.min(1, offset);
            canvas.rect(WIDTH - 9, top, 2, track, 0x40000000, MachineMonitorView.Layer.PANEL);
            canvas.rect(WIDTH - 9, barY, 2, bar, 0xFFC8D0DC, MachineMonitorView.Layer.PANEL);
        }
    }

    private static float blockHeight(CompoundTag row) {
        return 22 + lines(row) * LINE;
    }

    private static int lines(CompoundTag row) {
        int in = row.getList("Inputs", Tag.TAG_COMPOUND).size();
        int out = row.getList("Outputs", Tag.TAG_COMPOUND).size();
        return Math.clamp(Math.max(in, out), 1, MAX_LINES);
    }

    private static void block(MachineMonitorView.Canvas canvas, CompoundTag row, int index, float y) {
        canvas.rect(INSET, y, WIDTH - INSET * 2, blockHeight(row), PANEL, MachineMonitorView.Layer.PANEL);

        int duration = Math.max(1, row.getInt("d"));
        int progress = Math.clamp(row.getInt("p"), 0, duration);
        float ratio = (float) progress / duration;
        int id = row.getInt("i");
        canvas.text(Component.literal("#" + (id > 0 ? id : index + 1)), 11, y + 2, MUTED, 20);
        canvas.text(Component.literal((int) (ratio * 100) + "%"), 32, y + 2, TEXT, 26);

        Component time = Component.translatable("gtladditions.monitor.view.time", seconds(progress), seconds(duration));
        Component power = row.getBoolean("waiting") ? Component.translatable("gtladditions.monitor.view.waiting_power") : Component.literal(NumberUtils.formatLong(row.getLong("eut")) + " EU/t");
        canvas.fitted(time, 209, y + 2, TEXT, 50, true);
        canvas.fitted(power, WIDTH - 11, y + 2, MUTED, 78, true);

        canvas.rect(60, y + 5, 97, 3, 0x272A2F, MachineMonitorView.Layer.PROGRESS_TRACK);
        canvas.rect(60, y + 5, 97 * ratio, 3, GREEN, MachineMonitorView.Layer.PROGRESS_FILL);

        ListTag inputs = row.getList("Inputs", Tag.TAG_COMPOUND);
        ListTag outputs = row.getList("Outputs", Tag.TAG_COMPOUND);
        canvas.text(Component.translatable("gtladditions.monitor.view.inputs"), 11, y + 12, GREEN, 80);
        if (inputs.size() > MAX_LINES) {
            canvas.fitted(Component.literal("+" + (inputs.size() - MAX_LINES)), 11 + COLUMN, y + 12, MUTED, 40, true);
        }
        canvas.text(Component.translatable("gtladditions.monitor.view.outputs"), 11 + COLUMN + 6, y + 12, GREEN, 80);
        if (outputs.size() > MAX_LINES) {
            canvas.fitted(Component.literal("+" + (outputs.size() - MAX_LINES)), WIDTH - 11, y + 12, MUTED, 40, true);
        }
        entries(canvas, inputs, 11, y + 21);
        entries(canvas, outputs, 11 + COLUMN + 6, y + 21);
    }

    private static void entries(MachineMonitorView.Canvas canvas, ListTag entries, float x, float y) {
        List<MachineMonitorView.Row> rows = MachineMonitorView.rows(entries);
        int shown = 0;
        for (MachineMonitorView.Row row : rows) {
            if (shown >= MAX_LINES) {
                break;
            }
            canvas.icon(row, x, y);
            canvas.fitted(row.name(), x + 10, y, TEXT, 78, false);
            canvas.fitted(Component.literal(row.amount(true)), x + COLUMN, y, MUTED, 46, true);
            y += LINE;
            shown++;
        }
    }

    private static String seconds(int ticks) {
        return SECONDS.format(ticks / (double) SharedConstants.TICKS_PER_SECOND);
    }

    private static Component machineName(CompoundTag state) {
        return Component.translatable("gtladditions.monitor.view.machine",
                state.contains("MachineName") ? Component.translatable(state.getString("MachineName")) : Component.literal("—"));
    }

    private static Component location(CompoundTag state) {
        if (!state.contains("TargetPosition")) {
            return Component.literal("—");
        }
        BlockPos pos = BlockPos.of(state.getLong("TargetPosition"));
        return Component.translatable("monitor.gtlcore.machine.location", pos.getX(), pos.getY(), pos.getZ(), state.getString("TargetDimension"));
    }
}
