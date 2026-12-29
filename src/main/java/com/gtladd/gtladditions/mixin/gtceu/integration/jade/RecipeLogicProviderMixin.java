package com.gtladd.gtladditions.mixin.gtceu.integration.jade;

import org.gtlcore.gtlcore.api.machine.ISteamMachine;
import org.gtlcore.gtlcore.utils.NumberUtils;
import org.gtlcore.gtlcore.utils.TextUtil;

import com.gregtechceu.gtceu.api.GTValues;
import com.gregtechceu.gtceu.api.blockentity.MetaMachineBlockEntity;
import com.gregtechceu.gtceu.api.capability.recipe.IO;
import com.gregtechceu.gtceu.api.machine.trait.RecipeLogic;
import com.gregtechceu.gtceu.integration.jade.provider.CapabilityBlockProvider;
import com.gregtechceu.gtceu.integration.jade.provider.RecipeLogicProvider;
import com.gregtechceu.gtceu.utils.FormattingUtil;
import com.gregtechceu.gtceu.utils.GTUtil;

import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;

import com.gtladd.gtladditions.api.machine.logic.BatchMultipleRecipesLogic;
import com.gtladd.gtladditions.api.recipe.IWirelessGTRecipe;
import com.gtladd.gtladditions.utils.MathUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.ITooltip;
import snownee.jade.api.config.IPluginConfig;

import java.util.Locale;

import static net.minecraft.ChatFormatting.*;

@Mixin(value = RecipeLogicProvider.class, priority = 1100)
public abstract class RecipeLogicProviderMixin extends CapabilityBlockProvider<RecipeLogic> {

    protected RecipeLogicProviderMixin(ResourceLocation uid) {
        super(uid);
    }

    @Inject(method = "write(Lnet/minecraft/nbt/CompoundTag;Lcom/gregtechceu/gtceu/api/machine/trait/RecipeLogic;)V",
            at = @At("HEAD"),
            remap = false)
    protected void write(CompoundTag data, RecipeLogic capability, CallbackInfo ci) {
        if (capability.getLastRecipe() instanceof IWirelessGTRecipe wirelessGTRecipe && wirelessGTRecipe.getWirelessEUt() != 0d) {
            var recipeData = new CompoundTag();
            recipeData.putDouble("wirelessEUt", wirelessGTRecipe.getWirelessEUt());
            recipeData.putBoolean("io", wirelessGTRecipe.getIO() == IO.IN);
            data.put("recipe_data", recipeData);
        }
    }

    @Inject(method = "write(Lnet/minecraft/nbt/CompoundTag;Lcom/gregtechceu/gtceu/api/machine/trait/RecipeLogic;)V",
            at = @At("TAIL"),
            remap = false)
    protected void gtladditions$sumConcurrentEUt(CompoundTag data, RecipeLogic capability, CallbackInfo ci) {
        var batch = capability instanceof BatchMultipleRecipesLogic current ? current : null;
        if (batch == null || batch.runningBatches() <= 0) return;
        long delivered = MathUtil.INSTANCE.getSafeToLong(batch.getLastTickEUt());
        double deliveredExact = batch.getLastTickEUt();
        var recipeInfo = data.getCompound("Recipe");
        if (recipeInfo.isEmpty()) return;
        recipeInfo.putLong("EUt", delivered);
        recipeInfo.putDouble("EUtExact", deliveredExact);
        recipeInfo.putBoolean("isInput", true);
    }

    @Override
    protected void addTooltip(CompoundTag capData, ITooltip tooltip, Player player, BlockAccessor block,
                              BlockEntity blockEntity, IPluginConfig config) {
        if (capData.getBoolean("Working")) {
            var recipeInfo = capData.getCompound("Recipe");
            var recipeData = capData.getCompound("recipe_data");
            if (!recipeData.isEmpty()) {
                var EU = recipeData.getDouble("wirelessEUt");
                var IO = recipeData.getBoolean("io");
                var longEU = MathUtil.INSTANCE.getSafeToLong(EU);
                if (longEU > 0) {
                    var text = Component.literal(NumberUtils.formatDouble(EU)).withStyle(RED)
                            .append(Component.literal(" EU/t").withStyle(RESET)
                                    .append(Component.literal(" (").withStyle(GREEN)
                                            .append(ampsText(Math.abs(EU)))
                                            .append(Component.literal(")").withStyle(GREEN))));
                    if (IO) tooltip.add(Component.translatable("gtceu.top.energy_consumption").append(" ").append(text));
                    else tooltip.add(Component.translatable("gtceu.top.energy_production").append(" ").append(text));
                }
            } else if (!recipeInfo.isEmpty()) {
                double exactEUt = recipeInfo.getDouble("EUtExact");
                var EUt = exactEUt > 0D ? (exactEUt >= (double) Long.MAX_VALUE ? Long.MAX_VALUE : (long) exactEUt) : recipeInfo.getLong("EUt");
                var isInput = recipeInfo.getBoolean("isInput");
                boolean isSteam = false;
                if (EUt != 0) {
                    if (blockEntity instanceof MetaMachineBlockEntity mbe) {
                        var machine = mbe.getMetaMachine();
                        if (machine instanceof ISteamMachine steamMachine) {
                            EUt = (long) Math.ceil(EUt * steamMachine.getConversionRate());
                            isSteam = true;
                        }
                    }
                    MutableComponent text;
                    if (isSteam) text = Component.literal(FormattingUtil.formatNumbers(EUt) + " mB/t").withStyle(ChatFormatting.GREEN);
                    else {
                        long absEUt = Math.abs(EUt);
                        MutableComponent amount = exactEUt > 0D ? Component.literal(NumberUtils.formatDouble(Math.abs(exactEUt))).withStyle(RED) : Component.literal(NumberUtils.formatLong(absEUt)).withStyle(RED);
                        text = amount
                                .append(Component.literal(" EU/t").withStyle(RESET)
                                        .append(Component.literal(" (").withStyle(GREEN)
                                                .append(ampsText(exactEUt > 0D ? exactEUt : (double) absEUt))
                                                .append(Component.literal(")").withStyle(GREEN))));
                    }
                    if (isInput) {
                        var component = isSteam ? Component.translatable("gtceu.jade.steam_consumption") : Component.translatable("gtceu.top.energy_consumption");
                        tooltip.add(component.append(" ").append(text));
                    } else tooltip.add(Component.translatable("gtceu.top.energy_production").append(" ").append(text));
                }
            }
            String reason = capData.getString("work_reason");
            if (reason.isEmpty()) return;
            Component reasonComponent = Component.Serializer.fromJson(reason);
            if (reasonComponent == null) return;
            tooltip.add(Component.translatable("gtceu.recipe.fail.reason", reasonComponent).withStyle(RED));
        } else {
            String reason = capData.getString("reason");
            if (reason.isEmpty()) return;
            Component reasonComponent = Component.Serializer.fromJson(reason);
            if (reasonComponent == null) return;
            tooltip.add(Component.translatable("gtceu.recipe.fail.reason", reasonComponent).withStyle(RED));
        }
    }

    private static MutableComponent ampsText(double absPower) {
        double value = Math.abs(absPower);
        if (value <= 0.0D) {
            return Component.literal("");
        }
        int tier = value >= (double) GTValues.V[GTValues.MAX] ? GTValues.MAX : GTUtil.getTierByVoltage((long) value);
        double voltage = GTValues.V[tier];
        int extension = 0;
        if (tier == GTValues.MAX) {
            while (extension < 64 && value >= voltage * 4.0D) {
                voltage *= 4.0D;
                extension++;
            }
        }
        MutableComponent text = Component.literal(formatAmps(value / voltage) + "A ").withStyle(ChatFormatting.RED);
        if (extension > 0) {
            text.append(Component.literal("M").withStyle(ChatFormatting.RED));
            text.append(Component.literal("A").withStyle(ChatFormatting.BLUE));
            text.append(Component.literal("X").withStyle(ChatFormatting.GREEN));
            text.append(Component.literal("+" + extension).withStyle(ChatFormatting.RED));
        } else {
            text.append(Component.literal(GTValues.VN[tier]).withStyle(style -> style.withColor(TextUtil.GTL_CORE$VC[tier])));
        }
        return text;
    }

    private static String formatAmps(double amps) {
        String text = String.format(Locale.ROOT, "%.2f", amps);
        if (text.endsWith(".00")) {
            return text.substring(0, text.length() - 3);
        }
        if (text.endsWith("0")) {
            return text.substring(0, text.length() - 1);
        }
        return text;
    }
}
