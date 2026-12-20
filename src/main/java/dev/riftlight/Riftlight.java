package dev.riftlight;

import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

@Mod(Riftlight.ID)
public final class Riftlight {
    public static final String ID = "riftlight";
    private static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(Registries.SOUND_EVENT, ID);
    public static final DeferredHolder<SoundEvent, SoundEvent> RIFT_TEAR =
            SOUNDS.register("passage.rift", SoundEvent::createVariableRangeEvent);
    public static final DeferredHolder<SoundEvent, SoundEvent> COLLAPSE =
            SOUNDS.register("passage.black_hole", SoundEvent::createVariableRangeEvent);

    public static final DeferredHolder<SoundEvent, SoundEvent> STALKER_PRIME =
            SOUNDS.register("stalker.prime_2", SoundEvent::createVariableRangeEvent);
    public static final DeferredHolder<SoundEvent, SoundEvent> STALKER_BURST =
            SOUNDS.register("stalker.burst_2", SoundEvent::createVariableRangeEvent);

    private static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, ID);
    public static final DeferredHolder<EntityType<?>, EntityType<RiftEntity>> RIFT =
            ENTITIES.register("rift", id -> EntityType.Builder.<RiftEntity>of(RiftEntity::new, MobCategory.MISC)
                    .sized(1.5f, 2.5f).fireImmune().noSummon().clientTrackingRange(6).updateInterval(20)
                    .build(id.toString()));

    public static final DeferredHolder<EntityType<?>, EntityType<RiftStalker>> STALKER = stalker("rift_stalker");
    public static final DeferredHolder<EntityType<?>, EntityType<RiftStalker>> RANDOM_STALKER = stalker("random_rift_stalker");
    public static final DeferredHolder<EntityType<?>, EntityType<ThrownRiftBottle>> BOTTLE =
            ENTITIES.register("rift_bottle", id -> EntityType.Builder.<ThrownRiftBottle>of(ThrownRiftBottle::new, MobCategory.MISC)
                    .sized(.25f, .25f).clientTrackingRange(4).updateInterval(10).noSummon().build(id.toString()));
    private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(Registries.BLOCK, ID);
    public static final DeferredHolder<Block, RiftInhibitorBlock> INHIBITOR =
            BLOCKS.register("rift_inhibitor", () -> new RiftInhibitorBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_CYAN).sound(SoundType.AMETHYST).strength(2.5f, 6f)
                    .pushReaction(PushReaction.BLOCK).noOcclusion().lightLevel(state -> 6)));
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, ID);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<RiftInhibitorEntity>> INHIBITOR_ENTITY =
            BLOCK_ENTITIES.register("rift_inhibitor", () ->
                    BlockEntityType.Builder.of(RiftInhibitorEntity::new, INHIBITOR.get()).build(null));
    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(Registries.ITEM, ID);
    public static final DeferredHolder<Item, Item> SHARD = ITEMS.register("rift_shard", () -> new Item(new Item.Properties()));
    public static final DeferredHolder<Item, Item> RANDOM_SHARD = ITEMS.register("random_rift_shard", () -> new Item(new Item.Properties()));
    public static final DeferredHolder<Item, RiftBottleItem> BOTTLED_RIFT = bottle("bottled_rift", RiftKind.NORMAL);
    public static final DeferredHolder<Item, RiftBottleItem> BOTTLED_RANDOM_RIFT = bottle("bottled_random_rift", RiftKind.RANDOM);
    public static final DeferredHolder<Item, RiftBottleItem> BOTTLED_BLACK_HOLE = bottle("bottled_black_hole", RiftKind.BLACK_HOLE);
    public static final DeferredHolder<Item, RiftBottleItem> BOTTLED_RANDOM_BLACK_HOLE = bottle("bottled_random_black_hole", RiftKind.RANDOM_BLACK_HOLE);
    public static final DeferredHolder<Item, BlockItem> INHIBITOR_ITEM =
            ITEMS.register("rift_inhibitor", () -> new BlockItem(INHIBITOR.get(), new Item.Properties()));
    public static final DeferredHolder<Item, DeferredSpawnEggItem> STALKER_EGG =
            ITEMS.register("rift_stalker_spawn_egg", () ->
                    new DeferredSpawnEggItem(STALKER, 0x081735, 0x4cceff, new Item.Properties()));
    public static final DeferredHolder<Item, DeferredSpawnEggItem> RANDOM_STALKER_EGG =
            ITEMS.register("random_rift_stalker_spawn_egg", () ->
                    new DeferredSpawnEggItem(RANDOM_STALKER, 0x1c0c38, 0xc579ff, new Item.Properties()));
    private static final DeferredRegister<MobEffect> EFFECTS = DeferredRegister.create(Registries.MOB_EFFECT, ID);
    public static final DeferredHolder<MobEffect, Waymark> WAYMARK = EFFECTS.register("waymark", Waymark::new);

    private static DeferredHolder<EntityType<?>, EntityType<RiftStalker>> stalker(String name) {
        return ENTITIES.register(name, id -> EntityType.Builder.<RiftStalker>of(RiftStalker::new, MobCategory.MONSTER)
                .sized(.6f, 1.7f).clientTrackingRange(8).build(id.toString()));
    }

    private static void attributes(EntityAttributeCreationEvent event) {
        event.put(STALKER.get(), RiftStalker.createAttributes().build());
        event.put(RANDOM_STALKER.get(), RiftStalker.createAttributes().build());
    }

    private static void placements(RegisterSpawnPlacementsEvent event) {
        event.register(STALKER.get(), SpawnPlacementTypes.ON_GROUND, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                RiftStalker::canSpawn, RegisterSpawnPlacementsEvent.Operation.REPLACE);
        event.register(RANDOM_STALKER.get(), SpawnPlacementTypes.ON_GROUND, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                RiftStalker::canSpawn, RegisterSpawnPlacementsEvent.Operation.REPLACE);
    }

    private static DeferredHolder<Item, RiftBottleItem> bottle(String id, RiftKind kind) {
        return ITEMS.register(id, () -> new RiftBottleItem(kind, new Item.Properties().stacksTo(16)));
    }

    private static void setup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            for (var bottle : java.util.List.of(BOTTLED_RIFT, BOTTLED_RANDOM_RIFT, BOTTLED_BLACK_HOLE, BOTTLED_RANDOM_BLACK_HOLE))
                DispenserBlock.registerProjectileBehavior(bottle.get());
        });
    }

    private static void creative(BuildCreativeModeTabContentsEvent event) {
        var tab = event.getTabKey();
        if (tab == CreativeModeTabs.SPAWN_EGGS) {
            event.accept(STALKER_EGG.get());
            event.accept(RANDOM_STALKER_EGG.get());
        } else if (tab == CreativeModeTabs.INGREDIENTS) {
            event.accept(SHARD.get());
            event.accept(RANDOM_SHARD.get());
        } else if (tab == CreativeModeTabs.COMBAT) {
            event.accept(BOTTLED_RIFT.get());
            event.accept(BOTTLED_RANDOM_RIFT.get());
            event.accept(BOTTLED_BLACK_HOLE.get());
            event.accept(BOTTLED_RANDOM_BLACK_HOLE.get());
        } else if (tab == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
            event.accept(INHIBITOR_ITEM.get());
        }
    }

    public Riftlight(IEventBus bus, ModContainer container) {
        SOUNDS.register(bus);
        ENTITIES.register(bus);
        BLOCKS.register(bus);
        BLOCK_ENTITIES.register(bus);
        ITEMS.register(bus);
        bus.addListener(Riftlight::setup);
        EFFECTS.register(bus);
        bus.addListener(Riftlight::attributes);
        bus.addListener(Riftlight::placements);
        bus.addListener(Riftlight::creative);
        bus.addListener(RiftProtocol::register);
        container.registerConfig(ModConfig.Type.COMMON, RiftConfig.SPEC, "riftlight-common.toml");
    }
}
