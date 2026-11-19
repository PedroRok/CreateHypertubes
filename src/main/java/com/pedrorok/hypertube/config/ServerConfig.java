package com.pedrorok.hypertube.config;

import com.pedrorok.hypertube.core.travel.TravelConstants;
import com.pedrorok.hypertube.utils.TubeUtils;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.common.ForgeConfigSpec;
import org.apache.commons.lang3.tuple.Pair;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * @author Rok, Pedro Lucas nmm. Created on 27/06/2025
 * @project Create Hypertube
 */
public class ServerConfig {
    public static final ForgeConfigSpec SPEC;
    private static final ServerConfig INSTANCE;

    public final ForgeConfigSpec.EnumValue<EntityListMode> ENTITY_LIST_MODE;
    public final ForgeConfigSpec.ConfigValue<List<? extends String>> ENTITY_WHITELIST;
    public final ForgeConfigSpec.ConfigValue<List<? extends String>> ENTITY_BLACKLIST;

    public final ForgeConfigSpec.DoubleValue SPEED_MULTIPLIER;
    public final ForgeConfigSpec.DoubleValue STRESS_IMPACT_ENTRANCE;
    public final ForgeConfigSpec.DoubleValue STRESS_IMPACT_ACCELERATOR;

    public final ForgeConfigSpec.BooleanValue TUBE_COLLISION;

    private volatile EntityTravelRules entityTravelRules;

    private ServerConfig(ForgeConfigSpec.Builder builder) {
        builder.comment("Change these settings to customize the server-side behavior of the mod.")
                .push("Travel Settings");

        ENTITY_LIST_MODE = builder
                .comment("How to handle entity travel permissions:",
                        "TAG_ONLY - Use only the 'create_hypertube:traveller_entities' tag from datapacks",
                        "WHITELIST - Only entities in the whitelist can travel (ignores tag)",
                        "BLACKLIST - All entities can travel except those in the blacklist",
                        "TAG_WITH_BLACKLIST - Use tag but exclude entities in the blacklist")
                .defineEnum("entityListMode", EntityListMode.BLACKLIST);

        ENTITY_WHITELIST = builder
                .comment("Entities that CAN travel (only used when mode is WHITELIST).",
                        "Use entity registry names like 'minecraft:villager' or 'create:package'")
                .defineListAllowEmpty(
                        List.of("entityWhitelist"),
                        () -> List.of(
                                "minecraft:player",
                                "minecraft:villager",
                                "minecraft:wandering_trader",
                                "create:package"
                        ),
                        obj -> obj instanceof String
                );

        ENTITY_BLACKLIST = builder
                .comment("Entities that CANNOT travel (used in BLACKLIST and TAG_WITH_BLACKLIST modes).",
                        "Use entity registry names like 'minecraft:creeper' or 'minecraft:wither'")
                .defineListAllowEmpty(
                        List.of("entityBlacklist"),
                        () -> List.of(
                                "minecraft:wither",
                                "minecraft:ender_dragon"
                        ),
                        obj -> obj instanceof String
                );

        SPEED_MULTIPLIER = builder
                .comment("Multiplier for the speed of the tubes. Default is 1.0, which is normal speed. (THIS IS HIGHLY EXPERIMENTAL)")
                .defineInRange("speedMultiplier", 1.0, 0.5, 99.0);

        builder.pop();

        builder.comment("Stress Settings")
                .push("Stress Settings");

        STRESS_IMPACT_ENTRANCE = builder
                .comment("Stress impact of the Hyper Entrance block.")
                .defineInRange("entranceStressImpact", 4.0, 0.0, 100.0);

        STRESS_IMPACT_ACCELERATOR = builder
                .comment("Stress impact of the Hyper Accelerator block.")
                .defineInRange("acceleratorStressImpact", 4.0, 0.0, 100.0);

        builder.pop();

        builder.comment("Collision Settings")
                .push("Collision Settings");

        TUBE_COLLISION = builder
                .comment("Whether hypertubes have solid collision along their curved path.",
                        "When true,entities collide with it",
                        "(you can stand on it, mobs can't pass through); travelers still pass through freely.",
                        "When false, tubes are visual-only with no collision along the curve.",
                        "Note: disabling only stops NEW tubes from gaining collision - existing tubes keep theirs",
                        "until they are reconnected.")
                .define("tubeCollision", true);

        builder.pop();
    }

    static {
        Pair<ServerConfig, ForgeConfigSpec> pair = new ForgeConfigSpec.Builder().configure(ServerConfig::new);
        INSTANCE = pair.getLeft();
        SPEC = pair.getRight();
    }

    public static ServerConfig get() {
        return INSTANCE;
    }

    public static void onLoading(ModConfigEvent.Loading event) {
        refresh(event);
    }

    public static void onReloading(ModConfigEvent.Reloading event) {
        refresh(event);
    }

    public static void onUnloading(ModConfigEvent.Unloading event) {
        if (event.getConfig().getSpec() == SPEC) {
            INSTANCE.entityTravelRules = null;
        }
    }

    private static void refresh(ModConfigEvent event) {
        if (event.getConfig().getSpec() == SPEC) {
            INSTANCE.init();
        }
    }

    private void init() {
        TubeUtils.SPEED_MULTIPLIER = SPEED_MULTIPLIER.get().floatValue();
        entityTravelRules = new EntityTravelRules(ENTITY_LIST_MODE.get(),
                loadEntityList(ENTITY_WHITELIST.get()), loadEntityList(ENTITY_BLACKLIST.get()));
    }

    private Set<EntityType<?>> loadEntityList(List<? extends String> entityIds) {
        Set<EntityType<?>> entityTypes = new HashSet<>();
        for (String entityId : entityIds) {
            try {
                ResourceLocation location = ResourceLocation.tryParse(entityId);
                EntityType<?> entityType = BuiltInRegistries.ENTITY_TYPE.get(location);

                if (entityType != null) {
                    entityTypes.add(entityType);
                } else {
                    System.err.println("[Hypertube] Unknown entity type in config: " + entityId);
                }
            } catch (Exception e) {
                System.err.println("[Hypertube] Invalid entity ID in config: " + entityId + " - " + e.getMessage());
            }
        }
        return Set.copyOf(entityTypes);
    }

    public static boolean canEntityTravel(EntityType<?> type) {
        boolean isInTag = type.is(TravelConstants.TRAVELLER_ENTITIES);
        return get().canEntityTravel(type, isInTag);
    }

    public boolean canEntityTravel(EntityType<?> entityType, boolean isInTag) {
        EntityTravelRules rules = entityTravelRules;
        if (rules == null) return false;
        return switch (rules.mode()) {
            case TAG_ONLY -> isInTag;
            case WHITELIST -> rules.whitelist().contains(entityType);
            case BLACKLIST -> !rules.blacklist().contains(entityType);
            case TAG_WITH_BLACKLIST -> isInTag && !rules.blacklist().contains(entityType);
        };
    }

    public Set<EntityType<?>> getWhitelist() {
        EntityTravelRules rules = entityTravelRules;
        return rules == null ? Set.of() : rules.whitelist();
    }

    public Set<EntityType<?>> getBlacklist() {
        EntityTravelRules rules = entityTravelRules;
        return rules == null ? Set.of() : rules.blacklist();
    }

    private record EntityTravelRules(EntityListMode mode, Set<EntityType<?>> whitelist,
                                     Set<EntityType<?>> blacklist) {}

    public enum EntityListMode {
        TAG_ONLY,
        WHITELIST,
        BLACKLIST,
        TAG_WITH_BLACKLIST
    }
}
