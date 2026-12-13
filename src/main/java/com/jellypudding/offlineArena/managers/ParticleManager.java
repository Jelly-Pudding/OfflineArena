package com.jellypudding.offlineArena.managers;

import com.jellypudding.offlineArena.zone.DeadZone;
import com.jellypudding.offlineArena.zone.ZonePhase;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;

public class ParticleManager {

    // Clients do not render these particles any further away
    private static final double VIEW_DIST    = 32.0;
    private static final double VIEW_DIST_SQ = VIEW_DIST * VIEW_DIST;
    private static final double SOUND_DIST   = 30.0;
    private static final double SPREAD       = 0.3;

    private static final double RING_SPACING    = 4.0;
    private static final double RING_Y_STEP     = 3.0;
    private static final int    MAX_RING_POINTS = 200;

    private static final double PILLAR_SPACING = 24.0;
    private static final int    MIN_PILLARS    = 3;
    private static final int    MAX_PILLARS    = 12;
    private static final double PILLAR_Y_STEP  = 3.0;

    private static final double[] CAP_RADII   = { 5, 10, 16, 24 };
    private static final double   CAP_SPACING = 2.0;

    private static final int FLAME_EVERY      = 4;
    private static final int SOUL_FLAME_EVERY = 5;

    private static final Particle.DustOptions DUST_AWAKENING    = new Particle.DustOptions(Color.fromRGB(0,   220, 200), 1.5f);
    private static final Particle.DustOptions DUST_INTENSIFYING = new Particle.DustOptions(Color.fromRGB(255, 210,   0), 2.0f);
    private static final Particle.DustOptions DUST_CRITICAL     = new Particle.DustOptions(Color.fromRGB(255,  90,   0), 2.5f);
    private static final Particle.DustOptions DUST_COLLAPSE     = new Particle.DustOptions(Color.fromRGB(255,   0,   0), 3.0f);

    private record Border(double cx, double cz, double radius, double heightMin, double heightMax,
                          Particle.DustOptions dust, boolean flame, boolean soulFlame) {}

    private record Viewer(Player player, double x, double y, double eyeY, double z) {

        boolean sees(double px, double py, double pz) {
            double dx = px - x, dy = py - eyeY, dz = pz - z;
            return dx * dx + dy * dy + dz * dz <= VIEW_DIST_SQ;
        }
    }

    public void drawZoneBorder(DeadZone zone) {
        double radius = zone.getCurrentRadius();
        Location center = zone.getCenter();
        World world = center.getWorld();
        if (world == null || radius <= 0) return;

        ZonePhase phase = zone.getCurrentPhase();
        Border border = new Border(center.getX(), center.getZ(), radius, zone.getHeightMin(), zone.getHeightMax(),
                dustFor(phase), phase == ZonePhase.CRITICAL || phase == ZonePhase.COLLAPSE, phase == ZonePhase.COLLAPSE);
        Location loc = new Location(world, 0, 0, 0);

        for (Player player : world.getPlayers()) {
            Location at = player.getLocation();
            double dx = at.getX() - border.cx();
            double dz = at.getZ() - border.cz();
            double dist = Math.sqrt(dx * dx + dz * dz);
            double wallDist = Math.abs(dist - radius);
            if (dist > radius && wallDist > VIEW_DIST) continue;

            Viewer viewer = new Viewer(player, at.getX(), at.getY(), at.getY() + player.getEyeHeight(), at.getZ());
            if (wallDist <= VIEW_DIST) {
                drawRings(viewer, border, loc, dist, Math.atan2(dz, dx));
                drawPillars(viewer, border, loc);
                if (wallDist < SOUND_DIST) {
                    playProximitySound(player, at, phase, (float) (1.0 - wallDist / SOUND_DIST));
                }
            }
            drawCapRings(viewer, border, loc);
        }
    }

    // Covers only the stretch of wall the viewer can see. The point count is capped which keeps a small zone from flooding the client.
    private static void drawRings(Viewer viewer, Border border, Location loc, double dist, double bearing) {
        double low  = Math.max(border.heightMin(), viewer.eyeY() - VIEW_DIST);
        double high = Math.min(border.heightMax(), viewer.eyeY() + VIEW_DIST);
        if (low > high) return;

        double halfAngle = visibleHalfAngle(dist, border.radius());
        double arc = 2 * halfAngle * border.radius();
        int rings = (int) ((high - low) / RING_Y_STEP) + 1;
        double spacing = Math.max(RING_SPACING, arc * rings / MAX_RING_POINTS);
        int points = Math.max(1, (int) (arc / spacing));
        double step = 2 * halfAngle / points;
        double start = bearing - halfAngle + step / 2;

        double first = viewer.eyeY() - Math.floor((viewer.eyeY() - low) / RING_Y_STEP) * RING_Y_STEP;
        for (double y = first; y <= high; y += RING_Y_STEP) {
            drawRing(viewer, border, loc, y, start, step, points);
        }
        for (double y : new double[]{ border.heightMin(), border.heightMin() + 3, border.heightMax() - 3, border.heightMax() }) {
            if (Math.abs(y - viewer.eyeY()) <= VIEW_DIST) drawRing(viewer, border, loc, y, start, step, points);
        }
    }

    private static void drawRing(Viewer viewer, Border border, Location loc,
                                 double y, double start, double step, int points) {
        loc.setY(y);
        for (int i = 0; i < points; i++) {
            double angle = start + i * step;
            double x = border.cx() + border.radius() * Math.cos(angle);
            double z = border.cz() + border.radius() * Math.sin(angle);
            if (!viewer.sees(x, y, z)) continue;
            loc.setX(x);
            loc.setZ(z);
            viewer.player().spawnParticle(Particle.DUST, loc, 3, SPREAD, SPREAD, SPREAD, 0, border.dust());
            spawnFlames(viewer.player(), border, loc, i, SPREAD, SPREAD);
        }
    }

    // Half the angle of the wall arc within view as seen from the zone center
    private static double visibleHalfAngle(double dist, double radius) {
        if (dist < 1.0E-6) return Math.PI;
        double cos = (dist * dist + radius * radius - VIEW_DIST_SQ) / (2 * dist * radius);
        return cos <= -1 ? Math.PI : Math.acos(Math.min(1, cos));
    }

    private static void drawPillars(Viewer viewer, Border border, Location loc) {
        double circumference = 2 * Math.PI * border.radius();
        int pillars = Math.clamp((int) (circumference / PILLAR_SPACING), MIN_PILLARS, MAX_PILLARS);
        double low  = Math.max(border.heightMin(), viewer.eyeY() - VIEW_DIST);
        double high = Math.min(border.heightMax(), viewer.eyeY() + VIEW_DIST);

        for (int i = 0; i < pillars; i++) {
            double angle = 2 * Math.PI * i / pillars;
            double x = border.cx() + border.radius() * Math.cos(angle);
            double z = border.cz() + border.radius() * Math.sin(angle);
            loc.setX(x);
            loc.setZ(z);
            for (double y = low; y <= high; y += PILLAR_Y_STEP) {
                if (!viewer.sees(x, y, z)) continue;
                loc.setY(y);
                viewer.player().spawnParticle(Particle.DUST, loc, 1, 0.1, 0.1, 0.1, 0, border.dust());
                if (border.flame())     viewer.player().spawnParticle(Particle.FLAME,           loc, 1, 0.05, 0.05, 0.05, 0.005);
                if (border.soulFlame()) viewer.player().spawnParticle(Particle.SOUL_FIRE_FLAME, loc, 1, 0.05, 0.05, 0.05, 0.005);
            }
        }
    }

    // Rings around the viewer on the floor and ceiling of the zone
    private static void drawCapRings(Viewer viewer, Border border, Location loc) {
        for (double y : new double[]{ border.heightMin(), border.heightMax() }) {
            double vertical = y - viewer.eyeY();
            for (double capRadius : CAP_RADII) {
                if (capRadius * capRadius + vertical * vertical > VIEW_DIST_SQ) continue;
                int points = (int) (2 * Math.PI * capRadius / CAP_SPACING);
                loc.setY(y);
                for (int i = 0; i < points; i++) {
                    double angle = 2 * Math.PI * i / points;
                    double x = viewer.x() + capRadius * Math.cos(angle);
                    double z = viewer.z() + capRadius * Math.sin(angle);
                    double dx = x - border.cx(), dz = z - border.cz();
                    if (dx * dx + dz * dz > border.radius() * border.radius()) continue;
                    loc.setX(x);
                    loc.setZ(z);
                    viewer.player().spawnParticle(Particle.DUST, loc, 2, 0.1, 0.05, 0.1, 0, border.dust());
                    spawnFlames(viewer.player(), border, loc, i, 0.1, 0.02);
                }
            }
        }
    }

    private static void spawnFlames(Player player, Border border, Location loc, int index, double spread, double spreadY) {
        if (border.flame() && index % FLAME_EVERY == 0) {
            player.spawnParticle(Particle.FLAME, loc, 1, spread, spreadY, spread, 0.01);
        }
        if (border.soulFlame() && index % SOUL_FLAME_EVERY == 0) {
            player.spawnParticle(Particle.SOUL_FIRE_FLAME, loc, 1, spread, spreadY, spread, 0.01);
        }
    }

    private static void playProximitySound(Player player, Location playerLoc,
                                            ZonePhase phase, float closeness) {
        float volume = 0.12f + closeness * 0.3f;
        switch (phase) {
            case AWAKENING -> player.playSound(playerLoc, Sound.BLOCK_PORTAL_AMBIENT, volume, 0.5f);
            case INTENSIFYING -> {
                player.playSound(playerLoc, Sound.BLOCK_PORTAL_AMBIENT, volume, 0.4f);
                if (closeness > 0.6f) player.playSound(playerLoc, Sound.AMBIENT_CAVE, volume * 0.6f, 0.5f);
            }
            case CRITICAL -> {
                player.playSound(playerLoc, Sound.ENTITY_ELDER_GUARDIAN_AMBIENT, volume * 0.7f, 0.45f);
                if (closeness > 0.5f) player.playSound(playerLoc, Sound.ENTITY_GHAST_AMBIENT, volume * 0.5f, 0.35f);
            }
            case COLLAPSE -> {
                player.playSound(playerLoc, Sound.ENTITY_WITHER_AMBIENT, volume, 0.3f);
                if (closeness > 0.5f) player.playSound(playerLoc, Sound.ENTITY_ELDER_GUARDIAN_AMBIENT, volume * 0.6f, 0.3f);
            }
        }
    }

    private static Particle.DustOptions dustFor(ZonePhase phase) {
        return switch (phase) {
            case AWAKENING    -> DUST_AWAKENING;
            case INTENSIFYING -> DUST_INTENSIFYING;
            case CRITICAL     -> DUST_CRITICAL;
            case COLLAPSE     -> DUST_COLLAPSE;
        };
    }
}
