/**
 * Copyright (C) 2025  the authors of Starlance
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, version 3 of the License.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program.  If not, see <https://www.gnu.org/licenses/>.
 **/
package net.jcm.vsch.spacemods.cosmic.events;

import net.distant.cosmos.api.universe.Cosmos;
import net.distant.cosmos.api.universe.data.StarScape;
import net.distant.cosmos.api.universe.data.object.Planet;
import net.jcm.vsch.VSCHMod;
import net.jcm.vsch.api.event.PreTravelEvent;
import net.jcm.vsch.config.ShipLandingMode;
import net.jcm.vsch.config.VSCHCommonConfig;
import net.jcm.vsch.config.VSCHServerConfig;
import net.jcm.vsch.ship.ShipLandingAttachment;
import net.jcm.vsch.util.TeleportationHandler;
import net.jcm.vsch.util.VSCHUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.soul.shade.api.context.SoulTransformBuilder;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jetbrains.annotations.Nullable;
import org.joml.*;
import org.joml.primitives.AABBdc;
import org.valkyrienskies.core.api.ships.LoadedServerShip;
import org.valkyrienskies.core.api.ships.Ship;
import org.valkyrienskies.mod.common.VSGameUtilsKt;
import org.valkyrienskies.mod.common.util.VectorConversionsMCKt;

import java.lang.Math;
import java.text.DecimalFormat;
import java.util.*;

public class PlanetCollision {
	private static final Logger LOGGER = LogManager.getLogger(VSCHMod.MODID);
	private static final double CLOSE_RANGE = 16;
	private static final double OUTER_RANGE = 128;
	private static final double WARN_RANGE = OUTER_RANGE + 128;
	private static final DecimalFormat DISTANCE_FORMAT = new DecimalFormat("0.0");

    public record ClosestPlanetData(Planet planet, double distance) {}

	public static void planetCollisionTick(final ServerLevel level) {
        if (!VSCHServerConfig.ENABLE_COSMIC_TELEPORT.get()) return;

        String dimensionId = level.dimension().location().toString();
        final StarScape system = Cosmos.findStarScapeByDimension(dimensionId);
        if (system == null) return;
		if (system.planets().isEmpty()) {
			return;
		}

		final Map<ResourceKey<Level>, TeleportationHandler> handlers = new HashMap<>();
		final Map<ServerPlayer, ClosestPlanetData> gravityDistances = new HashMap<>();

		final List<ServerPlayer> players = level.getPlayers((player) -> player.getClass() == ServerPlayer.class && !player.isSpectator());
		for (final ServerPlayer player : players) {
			final ClosestPlanetData nearestPlanetData = getNearestPlanet(system, player.position());
            if (nearestPlanetData == null) continue;
			if (nearestPlanetData.distance() < WARN_RANGE) {
				gravityDistances.put(player, nearestPlanetData);
			}
		}

		final List<LoadedServerShip> ships = VSCHUtils.getLoadedShipsInLevel(level);
		ships.sort((a, b) -> {
			final AABBdc aBox = a.getWorldAABB();
			final AABBdc bBox = b.getWorldAABB();
			final double n =
				(aBox.maxX() - aBox.minX()) * (aBox.maxY() - aBox.minY()) * (aBox.maxZ() - aBox.minZ())
				- (bBox.maxX() - bBox.minX()) * (bBox.maxY() - bBox.minY()) * (bBox.maxZ() - bBox.minZ());
			if (n < 0) {
				return 1;
			}
			if (n > 0) {
				return -1;
			}
			return Long.compare(a.getId(), b.getId());
		});

		for (final LoadedServerShip ship : ships) {
			final Vec3 shipCenter = VectorConversionsMCKt.toMinecraft(ship.getWorldAABB().center(new Vector3d()));

			final ClosestPlanetData nearestPlanetData = getNearestPlanet(system, shipCenter);
            if (nearestPlanetData == null) continue;
			final String targetDimensionId = nearestPlanetData.planet.dimensionId;
            if (targetDimensionId == null) continue;
			final ServerLevel targetLevel = VSGameUtilsKt.getLevelFromDimensionId(level.getServer(), "minecraft:dimension:"+targetDimensionId);
			if (targetLevel == null) {
				continue;
			}

			final ShipLandingAttachment landingAttachment = ShipLandingAttachment.get(ship);
			final double distance = nearestPlanetData.distance();

            if (!isInsidePlanet(nearestPlanetData.planet, shipCenter.toVector3f())) return;

			if (!landingAttachment.frozen && ship.isStatic()) {
				// Ignore static ships to allow build ring around planets? (why will people do that)
				continue;
			}
			if (!landingAttachment.trySetTeleporting()) {
				continue;
			}

            if (!ship.isStatic()) {
                landingAttachment.freezeShip(ship);
            }

            // Yes this is hardcoded. CH hardcodes it too.
            Vector3d newPos = new Vector3d(0.0, 500.0, 0.0);

			final Quaterniond rotation = new Quaterniond().rotateXYZ(nearestPlanetData.planet.model.rotation.x, nearestPlanetData.planet.model.rotation.y, nearestPlanetData.planet.model.rotation.z);

			MinecraftForge.EVENT_BUS.post(new PreTravelEvent.SpaceToPlanet(level.dimension(), ship.getTransform().getPositionInWorld(), targetLevel.dimension(), newPos, rotation));

			LOGGER.info("[starlance]: Handling teleport {} ({}) to {} {} {} {}", ship.getSlug(), ship.getId(), targetLevel.dimension().location(), newPos.x, newPos.y, newPos.z);
			final TeleportationHandler handler = handlers.computeIfAbsent(
                    targetLevel.dimension(),
				(targetDim1) -> new TeleportationHandler(level, targetLevel, true)
			);
			handler.addShip(ship, newPos, rotation);
		}

		for (final TeleportationHandler handler : handlers.values()) {
			for (final LoadedServerShip ship : handler.getPendingShips()) {
				final ShipLandingAttachment attachment = ShipLandingAttachment.get(ship);
				attachment.setLanding();
			}
			handler.finalizeTeleport();
		}

		if (VSCHCommonConfig.SHOW_ENTERING_PLANET_HINT.get()) {
			for (final Map.Entry<ServerPlayer, ClosestPlanetData> entry : gravityDistances.entrySet()) {
				final ServerPlayer player = entry.getKey();
				final ClosestPlanetData planetData = entry.getValue();
				// TODO: use localized name?
				final String name = planetData.planet.dimensionId;
				final double distance = Math.max(planetData.distance() - OUTER_RANGE, 0);
				player.displayClientMessage(Component.translatable("vsch.message.planet.entering", name, DISTANCE_FORMAT.format(distance)), true);
			}
		}
	}

    private static @Nullable ClosestPlanetData getNearestPlanet(StarScape system, Vec3 position) {
        List<Planet> objects = new ArrayList<>(system.planets());
        objects.sort(Comparator.comparingDouble(ox -> (position.distanceToSqr(ox.model.position.x, ox.model.position.y, ox.model.position.z))));
        Planet planet = objects.stream().findFirst().orElse(null);
        if (planet == null) return null;
        return new ClosestPlanetData(planet, planet.model.position.distanceSquared(position.toVector3f()));
    }

    /**
	 * Not a util function because its very specific to planetCollisionTick
	 * Gets the nearest player that is inside the ships AABB and previous AABB.
	 * @param ship
	 * @param level
	 * @return the nearest player found, or null
	 */
	private static ServerPlayer getShipNearestPlayer(final Ship ship, final ServerLevel level) {
		final AABBdc shipBox = ship.getWorldAABB();
		final AABB currentWorldAABB = VectorConversionsMCKt.toMinecraft(shipBox).inflate(10);
		final Vec3 center = VectorConversionsMCKt.toMinecraft(shipBox.center(new Vector3d()));

		final List<ServerPlayer> players = level.getPlayers(
			(player) -> player.getClass() == ServerPlayer.class && !player.isSpectator() && player.getBoundingBox().intersects(currentWorldAABB)
		);

		ServerPlayer nearestPlayer = null;
		double nearestDistance = Double.MAX_VALUE;
		for (final ServerPlayer player : players) {
			final Entity root = player.getRootVehicle();
			final Ship rootShip = VSGameUtilsKt.getShipManagingPos(level, root.blockPosition());
			if (rootShip != null && rootShip.getId() != ship.getId()) {
				continue;
			}
			final double distance = player.distanceToSqr(center);
			if (distance < nearestDistance) {
				nearestPlayer = player;
				nearestDistance = distance;
			}
		}
		return nearestPlayer;
	}

    private static boolean isInsidePlanet(Planet obj, Vector3f playerPos) {
        if (obj.dimensionId == null) {
            return false;
        } else {
            float boxScale = obj.model.scale / 2.0F;
            if (obj instanceof Planet && false) { // replace false with ROOND check
                return playerPos.distanceSquared(obj.model.position) <= boxScale * boxScale;
            } else {
                float circumspherRadiusSq = 3.15F * boxScale * boxScale;
                if (playerPos.distanceSquared(obj.model.position) > circumspherRadiusSq) {
                    return false;
                } else {
                    Matrix4f boxMat = SoulTransformBuilder.getModelMatrix(new Vec3(obj.model.position), new Vec3(obj.model.rotation), new Vec3((double)boxScale, (double)boxScale, (double)boxScale));
                    Vector4f localPlayerPos = (new Matrix4f(boxMat)).invert().transform(new Vector4f(playerPos.x, playerPos.y, playerPos.z, 1.0F));
                    return localPlayerPos.x >= -1.0F && localPlayerPos.x <= 1.0F && localPlayerPos.y >= -1.0F && localPlayerPos.y <= 1.0F && localPlayerPos.z >= -1.0F && localPlayerPos.z <= 1.0F;
                }
            }
        }
    }
}
