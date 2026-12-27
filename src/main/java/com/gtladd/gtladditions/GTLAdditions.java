package com.gtladd.gtladditions;

import org.gtlcore.gtlcore.integration.monitor.MachineMonitorContent;

import com.gregtechceu.gtceu.api.GTCEuAPI;
import com.gregtechceu.gtceu.api.data.chemical.material.event.MaterialEvent;
import com.gregtechceu.gtceu.api.data.chemical.material.event.MaterialRegistryEvent;
import com.gregtechceu.gtceu.api.machine.MachineDefinition;
import com.gregtechceu.gtceu.api.recipe.GTRecipeType;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.MissingMappingsEvent;

import com.gtladd.gtladditions.api.registry.GTLAddRegistration;
import com.gtladd.gtladditions.common.ForgeEvent;
import com.gtladd.gtladditions.common.data.GTLAddCreativeModeTabs;
import com.gtladd.gtladditions.common.machine.GTLAddMachines;
import com.gtladd.gtladditions.common.recipe.GTLAddRecipesTypes;
import com.gtladd.gtladditions.common.register.GTLAddBlocks;
import com.gtladd.gtladditions.common.register.GTLAddMaterial;
import com.gtladd.gtladditions.config.ConfigHolder;

@Mod(GTLAdditions.MOD_ID)
public class GTLAdditions {

    public static final String MOD_ID = "gtladditions";
    public static final String NAME = "GTLAdditions";

    public static ResourceLocation id(String name) {
        return ResourceLocation.fromNamespaceAndPath(GTLAdditions.MOD_ID, name);
    }

    public GTLAdditions(FMLJavaModLoadingContext context) {
        init();
        IEventBus modEventBus = context.getModEventBus();
        MinecraftForge.EVENT_BUS.register(this);
        MinecraftForge.EVENT_BUS.addListener(ForgeEvent::onLevelUnload);
        MinecraftForge.EVENT_BUS.addListener(GTLAdditions::remapLegacyMonitor);
        modEventBus.addListener(this::addMaterialRegistries);
        modEventBus.addListener(this::addMaterials);
        GTLAddRegistration.REGISTRATE.registerEventListeners(modEventBus);
        GTLAddBlocks.register(modEventBus);
        modEventBus.addGenericListener(GTRecipeType.class, this::registerRecipeTypes);
        modEventBus.addGenericListener(MachineDefinition.class, this::registerMachines);
    }

    public static void init() {
        GTLAddCreativeModeTabs.init();
        ConfigHolder.init();
    }

    private void addMaterialRegistries(MaterialRegistryEvent event) {
        GTCEuAPI.materialManager.createRegistry(GTLAdditions.MOD_ID);
    }

    private void addMaterials(MaterialEvent event) {
        GTLAddMaterial.init();
    }

    private static void remapLegacyMonitor(MissingMappingsEvent event) {
        var legacy = id("concurrent_monitor_panel");
        for (var mapping : event.getMappings(Registries.BLOCK, MOD_ID)) {
            if (mapping.getKey().equals(legacy)) {
                mapping.remap(MachineMonitorContent.SCREEN.get());
            }
        }
        for (var mapping : event.getMappings(Registries.ITEM, MOD_ID)) {
            if (mapping.getKey().equals(legacy)) {
                mapping.remap(MachineMonitorContent.SCREEN_ITEM.get());
            }
        }
    }

    @SubscribeEvent
    public void registerRecipeTypes(GTCEuAPI.RegisterEvent<ResourceLocation, GTRecipeType> event) {
        GTLAddRecipesTypes.init();
    }

    @SubscribeEvent
    public void registerMachines(GTCEuAPI.RegisterEvent<ResourceLocation, MachineDefinition> event) {
        GTLAddMachines.init();
    }
}
