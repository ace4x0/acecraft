package acecraft.client;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.dimension.DimensionType;

/** Where monsters can spawn, by the game's own rules (Monster.isDarkEnoughToSpawn), as far as a player's game can know them. */
final class MobLight {
    static final int NOT_A_SPOT = -1, SAFE = 0, NIGHT = 1, NOW = 2;
    /** The server lets no monsters spawn here: the spawn village, a square, all heights (AcecraftTweaks on the server). */
    private static final int CENTER_X = -584, CENTER_Z = -424, RADIUS = 200;

    private static boolean onAcecraft() {
        var c = Minecraft.getInstance().getConnection();
        return c != null && c.hasChannel(Snap.Ask.TYPE);
    }

    /** False where monsters never spawn, whatever the light. */
    static boolean monstersHere(Level level, BlockPos pos) {
        if (level.dimension() == Level.OVERWORLD && Math.abs(pos.getX() + 0.5 - CENTER_X) <= RADIUS && Math.abs(pos.getZ() + 0.5 - CENTER_Z) <= RADIUS && onAcecraft()) return false;
        var biome = level.getBiome(pos);
        return !biome.is(Biomes.MUSHROOM_FIELDS) && !biome.is(Biomes.DEEP_DARK);
    }

    /** Is there ground to stand on, and room for a zombie? */
    static boolean spot(Level level, BlockPos pos) {
        if (level.getBlockState(pos.below()).isAir()) return false;
        EntityType<?> zombie = EntityTypes.ZOMBIE;
        return SpawnPlacementTypes.ON_GROUND.isSpawnPositionOk(level, pos, zombie)
                && level.noBlockCollision(null, zombie.getSpawnAABB(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5));
    }

    static int danger(Level level, BlockPos pos) {
        DimensionType d = level.dimensionType();
        int block = level.getBrightness(LightLayer.BLOCK, pos), limit = d.monsterSpawnBlockLightLimit(), most = d.monsterSpawnLightTest().maxInclusive();
        if (limit < 15 && block > limit || block > most) return SAFE;
        int sky = level.getBrightness(LightLayer.SKY, pos);
        if (sky - (level.isThundering() ? 10 : level.getSkyDarken()) <= most) return NOW;
        return !d.hasFixedTime() && sky - 11 <= most ? NIGHT : SAFE;   // 11: how much darker the sky gets at night
    }
}
