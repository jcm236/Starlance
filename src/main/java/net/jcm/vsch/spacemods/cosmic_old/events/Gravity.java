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
package net.jcm.vsch.spacemods.cosmic_old.events;

import net.jcm.vsch.VSCHMod;
import net.jcm.vsch.config.VSCHServerConfig;
import net.jcm.vsch.spacemods.cosmic_old.wapi.LevelData;

import net.minecraft.server.level.ServerLevel;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import org.joml.Vector3d;
import org.valkyrienskies.core.api.util.AerodynamicUtils;
import org.valkyrienskies.mod.common.VSGameUtilsKt;

/**
 * The class for gravity related functions
 */
public class Gravity {
	private static final Logger LOGGER = LogManager.getLogger(VSCHMod.MODID);

	/**
	 * Update the gravity for the target dimension as defined in the datapacks.
	 *
	 * @param level The loading {@link ServerLevel ServerLevel}.
	 */
	public static void updateFor(final ServerLevel level) {
        if (!VSCHServerConfig.ENABLE_OLD_COSMIC_AIR_OVERRIDE.get()) return;

        final String dimId = level.dimension().location().toString();
		final LevelData data = LevelData.get(level);
		final double gravity = -10 * data.getGravity();
		try {
			// Note: client dimension can also be updated. However, currently nothing is used.
			VSGameUtilsKt.getShipObjectWorld(level).updateDimension(
				VSGameUtilsKt.getDimensionId(level),
				new Vector3d(0, gravity, 0),
				null,
				getAtmoHeightFromFriction(level, data.getFriction())
			);
		} catch (Exception e) {
			LOGGER.error("[starlance]: Failed to set gravity for dimension " + dimId, e);
			return;
		}
		LOGGER.info("[starlance]: Set gravity for dimension " + dimId + " to " + gravity);
	}

    private static Double getAtmoHeightFromFriction(ServerLevel level, double friction) {
        // invert friction (CH does it wrong)
        friction = (1 - friction);

        // If friction is 1 (aka overworld/default), we just return null, so that datapack system can set the maxY instead of us
        if (friction == 1) return null;

        // If friction is 0 (aka space), we just return -1 so no atmosphere
        if (friction == 0) return -1d;

        double maxY = AerodynamicUtils.DEFAULT_MAX;
        double minY = AerodynamicUtils.DEFAULT_SEA_LEVEL;

        // Friction (in range of 0=space 1=overworld) multiplied by (maxY + |minY|)-|minY| to make it effect atmosphereY
        // so that 0=atmosphere y is minY, and 1=atmosphere y is maxY.
        return (friction * (maxY-minY))+minY;
    }
}