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
package net.jcm.vsch;

import net.jcm.vsch.blocks.VSCHBlocks;
import net.jcm.vsch.blocks.entity.VSCHBlockEntities;
import net.jcm.vsch.client.VSCHParticleTypes;
import net.jcm.vsch.commands.ModCommands;
import net.jcm.vsch.compat.CompatMods;
import net.jcm.vsch.compat.create.ponder.PonderRegister;
import net.jcm.vsch.compat.create.ponder.VSCHPonderRegistrateBlocks;
import net.jcm.vsch.config.VSCHClientConfig;
import net.jcm.vsch.config.VSCHCommonConfig;
import net.jcm.vsch.config.VSCHServerConfig;
import net.jcm.vsch.ship.ShipTierAttachment;
import net.jcm.vsch.spacemods.ad_astra.events.EventsWithAD;
import net.jcm.vsch.spacemods.cosmic.events.EventsWithNewCH;
import net.jcm.vsch.spacemods.cosmic_old.events.EventsWithCH;
import net.jcm.vsch.entity.VSCHEntities;
import net.jcm.vsch.items.VSCHItems;
import net.jcm.vsch.network.VSCHNetwork;
import net.jcm.vsch.ship.ShipLandingAttachment;
import net.jcm.vsch.ship.VSCHForceInducedShips;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.entity.player.PlayerEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.valkyrienskies.core.api.event.RegisteredListener;
import org.valkyrienskies.core.api.events.PhysTickEvent;
import org.valkyrienskies.core.api.ships.Ship;
import org.valkyrienskies.core.impl.config.VSCoreConfig;
import org.valkyrienskies.core.internal.joints.VSFixedJoint;
import org.valkyrienskies.core.internal.joints.VSJoint;
import org.valkyrienskies.core.internal.joints.VSJointAndId;
import org.valkyrienskies.core.internal.joints.VSJointPose;
import org.valkyrienskies.mod.common.VSGameUtilsKt;
import org.valkyrienskies.mod.common.ValkyrienSkiesMod;

import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.valkyrienskies.mod.common.util.GameToPhysicsAdapter;

@Mod(VSCHMod.MODID)
public class VSCHMod {
	public static final String MODID = "vsch";

	public VSCHMod(final FMLJavaModLoadingContext context) {
		final IEventBus modBus = context.getModEventBus();


		VSCHBlockEntities.register(modBus);
		VSCHBlocks.register(modBus);
		VSCHClientConfig.register(context);
		VSCHCommonConfig.register(context);
		VSCHEntities.register(modBus);
		VSCHItems.register(modBus);
		VSCHNetwork.register();
		VSCHServerConfig.register(context);
		VSCHTab.register(modBus);
		VSCHTags.register();
		VSCHParticleTypes.register(modBus);

		// Register commands (I took this code from another one of my mods, can't be bothered to make it consistent with the rest of this)
		MinecraftForge.EVENT_BUS.register(ModCommands.class);
		MinecraftForge.EVENT_BUS.addListener(this::onPlayerJoin);

		modBus.addListener(this::onClientSetup);
		modBus.addListener(this::onCommonSetup);
		modBus.addListener(this::registerRenderers);

		if (CompatMods.CREATE.isLoaded()) {
			VSCHPonderRegistrateBlocks.register();
		}

		if (CompatMods.COSMIC.isLoaded()) {
			MinecraftForge.EVENT_BUS.register(EventsWithNewCH.class);
		}

		if (CompatMods.AD_ASTRA.isLoaded()) {
			MinecraftForge.EVENT_BUS.register(EventsWithAD.class);
		}
	}

	// Idk why but this doesn't work in VSCHEvents (prob its only a server-side event listener)
	private void onClientSetup(final FMLClientSetupEvent event) {
		if (CompatMods.CREATE.isLoaded()) {
			PonderRegister.add();
		}
	}

	private void onCommonSetup(final FMLCommonSetupEvent event) {
		event.enqueueWork(this::registerAttachments);
	}

	private void registerAttachments() {
		ValkyrienSkiesMod.getApi().registerAttachment(ShipLandingAttachment.class);
		ValkyrienSkiesMod.getApi().registerAttachment(ShipTierAttachment.class);
		ValkyrienSkiesMod.getApi().registerAttachment(VSCHForceInducedShips.class, (builder) -> {
			builder.useTransientSerializer();
			return null; // blame kotlin
		});



        ValkyrienSkiesMod.getApi().getPhysTickEvent().on(this::physTick);
	}

    private @Nullable Integer jointId = null;

    public void makeJoint(Level level, Ship ship1, Ship ship2) {
        VSJointPose pose1 = new VSJointPose(
                ship1.getShipAABB().center(new Vector3d()),
                ship1.getTransform().getRotation()
        );

        VSJointPose pose2 = new VSJointPose(
                ship2.getShipAABB().center(new Vector3d()),
                ship2.getTransform().getRotation()
        );

        GameToPhysicsAdapter gtpa = ValkyrienSkiesMod.getOrCreateGTPA(VSGameUtilsKt.getDimensionId(level));
        VSFixedJoint joint = new VSFixedJoint(ship1.getId(), pose1, ship2.getId(), pose2, null, VSJoint.DEFAULT_COMPLIANCE);
        gtpa.addJoint(joint, 0, (id) -> {
            jointId = id;
        });
    }

    public void updateJoint(Level level, Vector3d newPos0, int jointId) {
        GameToPhysicsAdapter gtpa = ValkyrienSkiesMod.getOrCreateGTPA(VSGameUtilsKt.getDimensionId(level));

        VSFixedJoint existingJoint = (VSFixedJoint) gtpa.getJointById(jointId);
        if (existingJoint == null) return;

        VSJointPose newPose0 = new VSJointPose(
                newPos0,
                existingJoint.getPose0().getRot()
        );
        VSFixedJoint newJoint = new VSFixedJoint(
                existingJoint.getShipId0(),
                newPose0,
                existingJoint.getShipId1(),
                existingJoint.getPose1(),
                existingJoint.getMaxForceTorque(),
                existingJoint.getCompliance()
        );
        VSJointAndId jointAndId = new VSJointAndId(jointId, newJoint);

        gtpa.updateJoint(jointAndId);
    }

    public void removeJoint(Level level, int jointId) {
        GameToPhysicsAdapter gtpa = ValkyrienSkiesMod.getOrCreateGTPA(
                VSGameUtilsKt.getDimensionId(level)
        );
        gtpa.removeJoint(jointId);
    }

    private void physTick(PhysTickEvent event, RegisteredListener handler) {
        System.out.println("Physics tick!");
        handler.unregister();
    }

	public void onPlayerJoin(PlayerEvent.PlayerLoggedInEvent joinEvent) {
		if (VSCoreConfig.SERVER.getPhysics().getLodDetail() >= 4096) {
			return;
		}

		if (VSCHCommonConfig.DISABLE_LOD_WARNING.get()) {
			return;
		}

		if (joinEvent.getEntity() instanceof ServerPlayer player) {
			player.sendSystemMessage(
					Component.translatable("vsch.lod_warning", VSCoreConfig.SERVER.getPhysics().getLodDetail())
							.withStyle(ChatFormatting.YELLOW)
			);
		}
	}

	public void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
		// event.registerEntityRenderer(VSCHEntities.MAGNET_ENTITY.get(), NoopRenderer::new);
	}
}
