package com.playerreinforcements.server;

import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.junit.Test;

import static org.junit.Assert.*;

public class PlayerSettlementsCompatTest {
    @Test
    public void resolvesTheLiveSharedFlagAndStopsOfferingItAfterDisband() throws Exception {
        SettlementConfigStub.worldSettlement = true;
        SettlementDataStub.live.worldSettlement = null;
        PlayerSettlementsCompat compat = new PlayerSettlementsCompat(SettlementDataStub.class, SettlementConfigStub.class);

        assertNull(compat.findColony(null));
        BlockPos foundFlag = new BlockPos(30, 70, -52);
        SettlementDataStub.live.worldSettlement = new SharedSettlementStub(-1, foundFlag);
        WorldColony colony = compat.findColony(null);
        assertNotNull(colony);
        assertEquals(-1, colony.dimension);
        assertEquals(foundFlag, colony.position);

        SettlementConfigStub.worldSettlement = false;
        assertNull(compat.findColony(null));
        SettlementConfigStub.worldSettlement = true;
        SettlementDataStub.live.worldSettlement = null;
        assertNull(compat.findColony(null));
    }

    public static class SettlementConfigStub {
        public static boolean worldSettlement;
    }

    public static class SettlementDataStub {
        static final SettlementDataStub live = new SettlementDataStub();
        public SharedSettlementStub worldSettlement;

        public static SettlementDataStub get(World world) {
            return live;
        }
    }

    public static class SharedSettlementStub {
        public final int dimension;
        public final BlockPos flag;

        SharedSettlementStub(int dimension, BlockPos flag) {
            this.dimension = dimension;
            this.flag = flag;
        }
    }
}
