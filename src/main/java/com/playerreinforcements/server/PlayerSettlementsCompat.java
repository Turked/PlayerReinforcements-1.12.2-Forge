package com.playerreinforcements.server;

import com.playerreinforcements.PlayerReinforcements;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.Loader;

/** Reads the live shared flag without requiring PlayerSettlements to be installed. */
final class PlayerSettlementsCompat {
    private static final String PACKAGE_NAME = "com.MechGaming.playersettlements.";

    private final Method getSettlementData;
    private final Field worldSettlementEnabled;
    private final Field worldSettlement;
    private final Field dimension;
    private final Field flag;

    static PlayerSettlementsCompat connectIfLoaded() {
        if (!Loader.isModLoaded("playersettlements")) return null;
        try {
            return new PlayerSettlementsCompat(Class.forName(PACKAGE_NAME + "data.SettlementData"),
                    Class.forName(PACKAGE_NAME + "config.SettlementConfig"));
        } catch (ReflectiveOperationException | LinkageError e) {
            PlayerReinforcements.LOGGER.warn("Could not connect to PlayerSettlements for World Colony respawns.", e);
            return null;
        }
    }

    PlayerSettlementsCompat(Class<?> settlementData, Class<?> settlementConfig) throws ReflectiveOperationException {
        getSettlementData = settlementData.getMethod("get", World.class);
        worldSettlementEnabled = settlementConfig.getField("worldSettlement");
        worldSettlement = settlementData.getField("worldSettlement");
        Class<?> settlementType = worldSettlement.getType();
        dimension = settlementType.getField("dimension");
        flag = settlementType.getField("flag");
    }

    WorldColony findColony(World overworld) throws ReflectiveOperationException {
        if (!worldSettlementEnabled.getBoolean(null)) return null;
        Object settlement = worldSettlement.get(getSettlementData.invoke(null, overworld));
        if (settlement == null) return null;
        return new WorldColony(dimension.getInt(settlement), (BlockPos) flag.get(settlement));
    }
}
