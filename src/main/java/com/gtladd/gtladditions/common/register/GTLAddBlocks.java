package com.gtladd.gtladditions.common.register;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import com.gtladd.gtladditions.GTLAdditions;
import com.gtladd.gtladditions.common.block.FuguangMuzzleAnchorBlock;
import com.gtladd.gtladditions.common.block.FuguangMuzzleAnchorBlockEntity;

/** 内部方块（无物品、无配方）：浮光号深空工业舰的炮口光球锚点。 */
public final class GTLAddBlocks {

    private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, GTLAdditions.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, GTLAdditions.MOD_ID);

    public static final RegistryObject<FuguangMuzzleAnchorBlock> FUGUANG_MUZZLE_ANCHOR = BLOCKS.register("fuguang_muzzle_anchor", FuguangMuzzleAnchorBlock::new);

    public static final RegistryObject<BlockEntityType<FuguangMuzzleAnchorBlockEntity>> FUGUANG_MUZZLE_ANCHOR_ENTITY = BLOCK_ENTITIES.register("fuguang_muzzle_anchor",
            () -> BlockEntityType.Builder.of(FuguangMuzzleAnchorBlockEntity::new, FUGUANG_MUZZLE_ANCHOR.get()).build(null));

    private GTLAddBlocks() {}

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
        BLOCK_ENTITIES.register(bus);
    }
}
