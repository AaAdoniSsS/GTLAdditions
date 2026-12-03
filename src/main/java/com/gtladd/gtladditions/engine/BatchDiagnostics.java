package com.gtladd.gtladditions.engine;

import com.gregtechceu.gtceu.api.capability.recipe.FluidRecipeCapability;
import com.gregtechceu.gtceu.api.capability.recipe.IO;
import com.gregtechceu.gtceu.api.capability.recipe.IRecipeHandler;
import com.gregtechceu.gtceu.api.capability.recipe.ItemRecipeCapability;
import com.gregtechceu.gtceu.api.capability.recipe.RecipeCapability;
import com.gregtechceu.gtceu.api.machine.feature.IRecipeLogicMachine;
import com.gregtechceu.gtceu.api.recipe.GTRecipe;
import com.gregtechceu.gtceu.api.recipe.RecipeHelper;

import com.lowdragmc.lowdraglib.side.fluid.FluidStack;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import com.google.common.collect.Table;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 跨配方线程引擎 · 拒绝原因与「为什么没配方」的诊断文本。
 */
public final class BatchDiagnostics {

    /** 诊断文本开关，默认关闭；排查时用 {@code -Dgtladditions.diagnostics=true}。只挡文本，不动候选计数。 */
    public static final boolean ENABLED = Boolean.getBoolean("gtladditions.diagnostics");

    /** 还没试过任何配方时的占位。 */
    private static final String NOT_TRIED = "（还没试）";

    private final IRecipeLogicMachine machine;

    private int diagCandidates;
    /** 上一次真实拒绝原因。 */
    private String diagReject = NOT_TRIED;

    /** 上一次被判「物品/流体不匹配」的那条配方（诊断行据此算出缺的是物品还是流体）。 */
    private GTRecipe diagRecipe;

    /** 上一次失败的附加原因（每 tick 输入 / 配方条件的 {@code reason()} 文本）。 */
    private String diagExtra;

    /** 本次是否真的扫了。 */
    private boolean diagScannedThisCall;

    public BatchDiagnostics(IRecipeLogicMachine machine) {
        this.machine = machine;
    }

    // ---------------- 供 BatchFinder 驱动的计数/状态 ----------------

    /** 本次单表搜索是否真的扫了。 */
    boolean scannedThisCall() {
        return diagScannedThisCall;
    }

    /** 一轮跨表搜索开始时清标记（每张表各自再置位）。 */
    void forgetScannedThisCall() {
        diagScannedThisCall = false;
    }

    /** 开始扫某张表：清候选计数与上一条配方/附加原因。 */
    void startTableScan() {
        diagScannedThisCall = true;
        diagCandidates = 0;
        diagRecipe = null;
        diagExtra = null;
    }

    /** 当前这轮单表搜索试过的候选数。 */
    int candidates() {
        return diagCandidates;
    }

    /** 跨表汇总时把候选数改写成各表之和。 */
    void setCandidates(int total) {
        diagCandidates = total;
    }

    /** 试过一条候选。 */
    void addCandidate() {
        diagCandidates++;
    }

    /** 只清配方/附加原因，不动 {@link #diagReject}（跨表汇总时每张表定稿后调用）。 */
    void clearRecipeContext() {
        diagRecipe = null;
        diagExtra = null;
    }

    // ---------------- 拒绝原因 ----------------

    /** 记录一次真实拒绝；{@code recipe}/{@code extra} 用来回答「缺什么」。 */
    void reject(String reason, GTRecipe recipe, String extra) {
        if (!ENABLED) {
            return;
        }
        this.diagReject = reason;
        this.diagRecipe = recipe;
        this.diagExtra = extra;
    }

    /** 扫描期拒绝：{@code extra} 有值时不当作「缺料」处理。 */
    void noteScanReject(GTRecipe recipe, String reason, String extra) {
        reject(reason, extra == null ? recipe : null, extra);
    }

    /** 诊断行正文：真实原因 +（输入不匹配时）配方 id + 缺物品还是缺流体。无真实原因时为空串。 */
    String detail() {
        if (!ENABLED || diagReject == null || NOT_TRIED.equals(diagReject)) {
            return "";
        }
        StringBuilder sb = new StringBuilder(diagReject);
        if (diagRecipe != null) {
            sb.append("｜配方=").append(diagRecipe.getId());
            String hint = missingHint(diagRecipe);
            if (!hint.isEmpty()) {
                sb.append("｜缺=").append(hint);
            }
        } else if (diagExtra != null && !diagExtra.isEmpty()) {
            sb.append("｜").append(diagExtra);
        }
        return sb.toString();
    }

    // ---------------- 缺料探测 ----------------

    /** 「缺什么」探测：先按 handler 模拟扣料，再用原版 {@code matchRecipeContents} 兜底取原因。只在打诊断时调用。 */
    String missingHint(GTRecipe recipe) {
        // 先给缺哪些物品/流体、各缺多少（id + 数量），看不到缺什么就只能猜。
        String detailed = describeMissingInputs(recipe);
        if (!detailed.isEmpty()) {
            return detailed;
        }
        try {
            GTRecipe.ActionResult result = recipe.matchRecipeContents(
                    IO.IN, machine, recipe.inputs, false);
            if (result.isSuccess()) {
                // 原版能过、gtlcore 通道过不去 ⇒ 多半是 ME 样板/库存总成这类自定义通道
                return "原版匹配通过（卡在 gtlcore 的 ME/样板通道）";
            }
            String text = reasonText(result);
            return text == null || text.isEmpty() ? "未知（原版匹配失败但不给原因）" : text;
        } catch (Throwable t) {
            return "探测异常:" + t.getClass().getSimpleName();
        }
    }

    /** 缺料明细：拿 IN handler 链模拟扣料，剩下就是整机（含 ME 样板仓）拿不出来的部分。 */
    private String describeMissingInputs(GTRecipe recipe) {
        try {
            List<String> missing = new ArrayList<>();
            collectMissing(recipe, ItemRecipeCapability.CAP, missing);
            collectMissing(recipe, FluidRecipeCapability.CAP, missing);
            if (missing.isEmpty()) {
                return "";
            }
            int limit = 8;
            if (missing.size() <= limit) {
                return String.join(" ", missing);
            }
            return String.join(" ", missing.subList(0, limit)) + " …(共 " + missing.size() + " 种)";
        } catch (Throwable t) {
            return "";
        }
    }

    private <T> void collectMissing(GTRecipe recipe, RecipeCapability<T> cap, List<String> out) {
        List<T> inputs = RecipeHelper.getInputContents(recipe, cap);
        if (inputs.isEmpty()) {
            return;
        }
        List<T> left = new ArrayList<>(inputs);
        List<IRecipeHandler<?>> handlers = machine.getCapabilitiesProxy().get(IO.IN, cap);
        if (handlers != null) {
            for (IRecipeHandler<?> handler : handlers) {
                if (left.isEmpty()) {
                    break;
                }
                @SuppressWarnings("unchecked")
                IRecipeHandler<T> typed = (IRecipeHandler<T>) handler;
                List<T> next = typed.handleRecipe(IO.IN, recipe, left, null, true);
                if (next != null) {
                    left = next;
                }
            }
        }
        for (T inner : left) {
            out.add(describeInput(inner));
        }
    }

    /** 「无物品/流体输入」时的定位信息 —— 列出这台机器到底有没有输入仓、仓里有没有东西。 */
    String describeInputCaps() {
        if (!ENABLED) {
            return "";
        }
        try {
            Table<IO, RecipeCapability<?>, List<IRecipeHandler<?>>> proxy = machine.getCapabilitiesProxy();
            Map<RecipeCapability<?>, List<IRecipeHandler<?>>> in = proxy.row(IO.IN);
            int itemHandlers = 0;
            int fluidHandlers = 0;
            int itemContent = 0;
            int fluidContent = 0;
            for (Map.Entry<RecipeCapability<?>, List<IRecipeHandler<?>>> entry : in.entrySet()) {
                RecipeCapability<?> cap = entry.getKey();
                if (cap != ItemRecipeCapability.CAP && cap != FluidRecipeCapability.CAP) {
                    continue;
                }
                for (IRecipeHandler<?> handler : entry.getValue()) {
                    if (cap == ItemRecipeCapability.CAP) {
                        itemHandlers++;
                    } else {
                        fluidHandlers++;
                    }
                    for (Object content : handler.getContents()) {
                        if (content instanceof ItemStack stack && !stack.isEmpty()) {
                            itemContent++;
                        } else if (content instanceof FluidStack fluid && fluid.getAmount() > 0) {
                            fluidContent++;
                        }
                    }
                }
            }
            return "IN能力=" + in.size() + " 物品仓=" + itemHandlers + " 流体仓=" + fluidHandlers +
                    " 物品条目=" + itemContent + " 流体条目=" + fluidContent;
        } catch (Throwable t) {
            return "输入仓探测异常:" + t.getClass().getSimpleName();
        }
    }

    /** {@code ActionResult.reason()} → 可读文本（取不到就给 {@code null}）。 */
    static String reasonText(GTRecipe.ActionResult result) {
        try {
            if (result != null && result.reason() != null) {
                Component reason = result.reason().get();
                if (reason != null) {
                    // 服务端没有语言表：Component#getString() 直接回翻译键（例如
                    // "gtceu.recipe_logic.insufficient_in: item"）⇒ 这里换成中文再进日志。
                    return reason.getString()
                            .replace("gtceu.recipe_logic.insufficient_in", "输入不足")
                            .replace("gtceu.recipe_logic.insufficient_out", "输出不足")
                            .replace("gtceu.recipe_logic.insufficient", "不足")
                            .replace(": item", ": 物品")
                            .replace(": fluid", ": 流体");
                }
            }
        } catch (Throwable ignored) {
            // 原因本身取不到不影响诊断
        }
        return null;
    }

    /** 把一个配方输入内容写成「物品:id×N」/「流体:id×NmB」。 */
    private static String describeInput(Object inner) {
        try {
            if (inner instanceof net.minecraft.world.item.crafting.Ingredient ingredient) {
                net.minecraft.world.item.ItemStack[] stacks = ingredient.getItems();
                String id = stacks.length == 0 ? "?" : net.minecraft.core.registries.BuiltInRegistries.ITEM
                        .getKey(stacks[0].getItem()).toString();
                long count = ingredient instanceof com.gregtechceu.gtceu.api.recipe.ingredient.SizedIngredient sized ? sized.getAmount() : (stacks.length == 0 ? 1L : stacks[0].getCount());
                return "物品:" + id + "×" + count;
            }
            if (inner instanceof com.gregtechceu.gtceu.api.recipe.ingredient.FluidIngredient fluid) {
                com.lowdragmc.lowdraglib.side.fluid.FluidStack[] stacks = fluid.getStacks();
                String id = stacks.length == 0 ? "?" : Objects.requireNonNull(ForgeRegistries.FLUIDS
                        .getKey(stacks[0].getFluid())).toString();
                return "流体:" + id + "×" + fluid.getAmount() + "mB";
            }
            return String.valueOf(inner);
        } catch (Throwable t) {
            return String.valueOf(inner);
        }
    }
}
