package com.latchandlabel.client.inspect;

import com.latchandlabel.client.LatchLabelClientState;
import com.latchandlabel.client.targeting.StorageKeyResolver;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

/**
 * Fullness as last observed by opening the chest. The client world never holds chest contents
 * (not even in single-player), so the observed index is the only source.
 */
final class StorageFullness {
    private StorageFullness() {
    }

    static boolean isStorageFull(Level world, BlockPos pos) {
        return StorageKeyResolver.resolveForWorld(world, pos)
                .map(LatchLabelClientState.observedIndexStore()::isFull)
                .orElse(false);
    }
}
