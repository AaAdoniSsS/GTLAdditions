package com.gtladd.gtladditions.engine;

import com.gregtechceu.gtceu.api.capability.recipe.FluidRecipeCapability;
import com.gregtechceu.gtceu.api.capability.recipe.IO;
import com.gregtechceu.gtceu.api.capability.recipe.IRecipeHandler;
import com.gregtechceu.gtceu.api.capability.recipe.ItemRecipeCapability;
import com.gregtechceu.gtceu.api.capability.recipe.RecipeCapability;
import com.gregtechceu.gtceu.api.machine.feature.IRecipeLogicMachine;
import com.gregtechceu.gtceu.api.recipe.GTRecipe;
import com.gregtechceu.gtceu.api.recipe.RecipeHelper;

import net.minecraft.network.chat.Component;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class BatchDiagnostics {

    public static final boolean ENABLED = Boolean.getBoolean("gtladditions.diagnostics");

    private static final String NOT_TRIED = "（还没试）";

    private final IRecipeLogicMachine machine;

    private String diagReject = NOT_TRIED;

    private GTRecipe diagRecipe;

    private String diagExtra;

    public BatchDiagnostics(IRecipeLogicMachine machine) {
        this.machine = machine;
    }

    void startTableScan() {
        diagRecipe = null;
        diagExtra = null;
    }

    void reject(String reason, GTRecipe recipe, String extra) {
        if (!ENABLED) {
            return;
        }
        this.diagReject = reason;
        this.diagRecipe = recipe;
        this.diagExtra = extra;
    }

    void noteScanReject(GTRecipe recipe, String reason, String extra) {
        reject(reason, extra == null ? recipe : null, extra);
    }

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

    String missingHint(GTRecipe recipe) {
        String detailed = describeMissingInputs(recipe);
        if (!detailed.isEmpty()) {
            return detailed;
        }
        try {
            GTRecipe.ActionResult result = recipe.matchRecipeContents(
                    IO.IN, machine, recipe.inputs, false);
            if (result.isSuccess()) {
                return "原版匹配通过（卡在 gtlcore 的 ME/样板通道）";
            }
            String text = reasonText(result);
            return text == null || text.isEmpty() ? "未知（原版匹配失败但不给原因）" : text;
        } catch (Throwable t) {
            return "探测异常:" + t.getClass().getSimpleName();
        }
    }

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

    static String reasonText(GTRecipe.ActionResult result) {
        try {
            if (result != null && result.reason() != null) {
                Component reason = result.reason().get();
                if (reason != null) {
                    return reason.getString()
                            .replace("gtceu.recipe_logic.insufficient_in", "输入不足")
                            .replace("gtceu.recipe_logic.insufficient_out", "输出不足")
                            .replace("gtceu.recipe_logic.insufficient", "不足")
                            .replace(": item", ": 物品")
                            .replace(": fluid", ": 流体");
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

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
