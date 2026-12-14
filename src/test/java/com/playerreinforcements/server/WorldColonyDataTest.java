package com.playerreinforcements.server;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.BlockPos;
import org.junit.Test;

import static org.junit.Assert.*;

public class WorldColonyDataTest {
    @Test
    public void oldWorldsHaveNoColony() {
        ReinforcementsData data = new ReinforcementsData();
        data.readFromNBT(new NBTTagCompound());
        assertNull(data.colony);
    }

    @Test
    public void anchorSurvivesReloadAndCanBeCleared() throws Exception {
        ReinforcementsData data = new ReinforcementsData();
        BlockPos position = new BlockPos(-32, 92, 447);
        data.setColony(new WorldColony(-1, position));
        assertTrue(data.isDirty());

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        CompressedStreamTools.writeCompressed(data.writeToNBT(new NBTTagCompound()), bytes);
        NBTTagCompound tag = CompressedStreamTools.readCompressed(new ByteArrayInputStream(bytes.toByteArray()));
        ReinforcementsData restored = new ReinforcementsData();
        restored.readFromNBT(tag);
        assertNotNull(restored.colony);
        assertEquals(-1, restored.colony.dimension);
        assertEquals(position, restored.colony.position);

        restored.setColony(null);
        assertTrue(restored.isDirty());
        restored.writeToNBT(tag);
        assertFalse(tag.hasKey("WorldColony"));
        data.readFromNBT(tag);
        assertNull(data.colony);
    }

    @Test
    public void incompleteAnchorDoesNotBecomeAColonyAtZero() {
        ReinforcementsData data = new ReinforcementsData();
        NBTTagCompound incomplete = new NBTTagCompound();
        incomplete.setInteger("Dimension", 0);
        NBTTagCompound tag = new NBTTagCompound();
        tag.setTag("WorldColony", incomplete);
        data.readFromNBT(tag);
        assertNull(data.colony);
    }
}
