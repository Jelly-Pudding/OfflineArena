package com.jellypudding.offlineArena.zone;

import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.World;

// Asking the server about a block in a chunk that is not loaded makes it load that chunk on the
// server thread and generate it first if it has to. Nothing a zone does is worth that. A spot
// nobody is near is left alone.
public final class LoadedArea {

    private LoadedArea() {}

    // True when every chunk within reach blocks of the column is loaded.
    public static boolean covers(World world, int x, int z, int reach) {
        for (int chunkX = (x - reach) >> 4; chunkX <= (x + reach) >> 4; chunkX++) {
            for (int chunkZ = (z - reach) >> 4; chunkZ <= (z + reach) >> 4; chunkZ++) {
                if (!world.isChunkLoaded(chunkX, chunkZ)) return false;
            }
        }
        return true;
    }

    // The top block of the column or null when the area around it is not loaded.
    public static Location surface(World world, double x, double z, int reach) {
        int blockX = Location.locToBlock(x);
        int blockZ = Location.locToBlock(z);
        if (!covers(world, blockX, blockZ, reach)) return null;
        int y = world.getHighestBlockYAt(blockX, blockZ, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        return new Location(world, x, y, z);
    }
}
