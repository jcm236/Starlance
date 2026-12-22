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
import net.jcm.vsch.config.VSCHServerConfig;
import net.jcm.vsch.ship.ShipLandingAttachment;
import net.jcm.vsch.util.TeleportationHandler;
import net.jcm.vsch.util.VSCHUtils;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraftforge.common.MinecraftForge;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3f;
import org.valkyrienskies.core.api.ships.LoadedServerShip;
import org.valkyrienskies.mod.common.VSGameUtilsKt;

public class AtmosphericCollision {
	private static final Logger LOGGER = LogManager.getLogger(VSCHMod.MODID);

	/**
	 * Checks all VS ships for the given level, if any of them are above their
	 * dimensions atmosphere (as set in a CH datapack), they will be moved to the
	 * specified origin in the travel to dimension.
	 *
	 * @param level
	 */
	public static void atmosphericCollisionTick(final ServerLevel level) {
        if (!VSCHServerConfig.ENABLE_COSMIC_TELEPORT.get()) return;

        String dimensionId = level.dimension().location().toString();
		final Planet levelData = findObjectByDimension(dimensionId);

        if (levelData == null) return;

        StarScape system = Cosmos.findStarScapeByDimension(dimensionId);
        final ServerLevel targetLevel = VSGameUtilsKt.getLevelFromDimensionId(level.getServer(), "minecraft:dimension:"+system.dimensionId);;
		if (targetLevel == null) {
			return;
		}

		final Vector3f planetPos = levelData.model().position;
		final double atmoHeight = levelData.dimensionEscapeRadius;

		final TeleportationHandler teleportHandler = new TeleportationHandler(level, targetLevel, false);

		for (final LoadedServerShip ship : VSCHUtils.getLoadedShipsInLevel(level)) {
			if (ship.isStatic() || teleportHandler.hasShip(ship)) {
				continue;
			}
			final Vector3dc shipPos = ship.getTransform().getPositionInWorld();
			final double shipY = shipPos.y();
			final ShipLandingAttachment landingAttachment = ShipLandingAttachment.get(ship);
			if (shipY + 10 < atmoHeight) {
				landingAttachment.landing = false;
				continue;
			}
			if (landingAttachment.landing && shipY < atmoHeight + 128) {
				continue;
			}
			if (!landingAttachment.trySetTeleporting()) {
				continue;
			}

			// TODO: figure out how to detect ships in the way of us teleporting, and teleport a distance away
			// TODO: map ship loaction around the planet instead of always spawn at same location

            Vector3f pos = levelData.model.position != null ? levelData.model.position : new Vector3f(0.0F, 0.0F, 0.0F);
            double surfaceRadius = levelData.model.scale / 2.0;

			final Vector3d targetPos = new Vector3d(pos.x, pos.y + surfaceRadius + 250.0, pos.z);

            Quaterniond rotation = new Quaterniond();

			MinecraftForge.EVENT_BUS.post(new PreTravelEvent.PlanetToSpace(level.dimension(), shipPos, targetLevel.dimension(), targetPos, rotation));

			LOGGER.info("[starlance]: Handling teleport {} ({}) to {} {} {} {}", ship.getSlug(), ship.getId(), targetLevel.dimension().location(), targetPos.x, targetPos.y, targetPos.z);
			teleportHandler.addShip(ship, targetPos, rotation);
		}
		if (!teleportHandler.addedShip()) {
			return;
		}
		for (final LoadedServerShip ship : teleportHandler.getPendingShips()) {
			final ShipLandingAttachment landingAttachment = ShipLandingAttachment.get(ship);
			final Vector3dc pos = ship.getTransform().getPositionInWorld();
			landingAttachment.setLaunching(level.dimension(), new ChunkPos(SectionPos.blockToSectionCoord(pos.x()), SectionPos.blockToSectionCoord(pos.z())));
		}
		teleportHandler.finalizeTeleport();
	}

    public static Planet findObjectByDimension(String dimensionId) {
        for(StarScape ss : Cosmos.getAllStarScapes()) {
            for(Planet obj : ss.planets()) {
                if (dimensionId.equals(obj.dimensionId)) {
                    return obj;
                }
            }
        }

        return null;
    }
}
