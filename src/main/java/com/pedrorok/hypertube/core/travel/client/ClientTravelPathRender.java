package com.pedrorok.hypertube.core.travel.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.pedrorok.hypertube.blocks.HyperJunctionBlock;
import com.pedrorok.hypertube.blocks.blockentities.HyperJunctionBlockEntity;
import com.pedrorok.hypertube.core.connection.BezierConnection;
import com.pedrorok.hypertube.core.connection.interfaces.IConnection;
import com.pedrorok.hypertube.core.data.JunctionMode;
import com.pedrorok.hypertube.core.travel.TravelConstants;
import com.pedrorok.hypertube.network.packets.MoveDirectionPacket;
import com.pedrorok.hypertube.utils.JunctionDirectionUtils;
import com.pedrorok.hypertube.core.data.MoveDirection;
import com.pedrorok.hypertube.utils.ModColors;
import com.pedrorok.hypertube.utils.RenderUtils;
import com.pedrorok.hypertube.utils.TubePulseRenderer;
import net.createmod.catnip.math.AngleHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Tuple;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import com.pedrorok.hypertube.network.NetworkHandler;
import org.jetbrains.annotations.Nullable;

/**
 * @author Rok, Pedro Lucas nmm. 17/06/2026
 * @project Create Hypertube
 */
public class ClientTravelPathRender {
    private static final Component STRAIGHT = Component.translatable("hypertube.hud.splitter.front");
    private static final Component LEFT = Component.translatable("hypertube.hud.splitter.left");
    private static final Component RIGHT = Component.translatable("hypertube.hud.splitter.right");
    private static final Component FORCED = Component.translatable("hypertube.hud.splitter.forced");

    @Nullable
    private static Direction lastValidDirection = null;
    private static boolean canChangeDirection;
    private static boolean junctionReady;

    protected static void handleStart() {
        lastValidDirection = null;
        junctionReady = false;
    }

    private static void tryCacheDirectionTuple(Level level, ClientTravelPathMover.PathData data, MoveDirection moveDirection) {
        Tuple<Direction, MoveDirection> directionTuple = JunctionDirectionUtils.resolveValidDirectionTuple(moveDirection, data.getLastBlockPos(), level, data.getJunctionDirection());
        if (directionTuple != null) {
            lastValidDirection = directionTuple.getA();
        } else {
            MoveDirection next = moveDirection.getNext();
            if (next == MoveDirection.RIGHT) return;
            tryCacheDirectionTuple(level, data, next);
        }
    }

    protected static void handleClientPlayer(ClientTravelPathMover.PathData data) {
        if (!data.isJunctionEnd()) return;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return;
        Level level = player.level();
        BlockPos junctionPos = data.getLastBlockPos();
        if (!level.hasChunkAt(junctionPos)
                || !(level.getBlockEntity(junctionPos) instanceof HyperJunctionBlockEntity junctionBlock)) {
            junctionReady = false;
            return;
        }

        if (!junctionReady) {
            var state = junctionBlock.getBlockState();
            if (!state.hasProperty(HyperJunctionBlock.JUNCTION_MODE)) return;
            canChangeDirection = state.getValue(HyperJunctionBlock.JUNCTION_MODE) == JunctionMode.AUTOMATIC;
            tryCacheDirectionTuple(level, data, MoveDirection.RIGHT);
            junctionReady = true;
        }

        if (canChangeDirection) {
            MoveDirection input = ClientKeyInputTracker.handlePlayerInputs();
            if (ClientKeyInputTracker.hasPlayerPressedAnyKey()) {
                Tuple<Direction, MoveDirection> choice = JunctionDirectionUtils.resolveValidDirectionTuple(
                        input, junctionPos, level, data.getJunctionDirection());
                if (choice != null) {
                    lastValidDirection = choice.getA();
                    NetworkHandler.INSTANCE.sendToServer(new MoveDirectionPacket(choice.getB()));
                }
            }
        }
        if (lastValidDirection == null) return;

        if (player.tickCount % 10 != 0)
            return;
        Direction renderDir = lastValidDirection;
        IConnection connectionInDirection = junctionBlock.getConnectionInDirection(renderDir);

        if (connectionInDirection == null)
            return;
        BezierConnection connection = connectionInDirection.getThisEntranceConnection(junctionBlock.getLevel());
        if (connection == null)
            return;


        boolean inverted = connection.isInverted(junctionPos);
        BlockPos pos = connection.getFromPos().pos();
        TubePulseRenderer.start(pos, connection, inverted, 3, 0.15f, 0.6f, canChangeDirection ? ModColors.GREEN : ModColors.ORANGE, 5, false);
    }

    public static void renderOverlay(GuiGraphics guiGraphics, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gameMode == null) return;
        if (mc.options.hideGui || mc.gameMode.getPlayerMode() == GameType.SPECTATOR)
            return;

        if (!junctionReady || mc.getCameraEntity() == null) return;
        LocalPlayer player = mc.player;
        if (player == null) return;
        ClientTravelPathMover.PathData path = ClientTravelPathMover.getData(player.getId());
        if (path == null || !path.isJunctionEnd() || path.getJunctionDirection() == null) return;
        if (!player.getPersistentData().getBoolean(TravelConstants.TRAVEL_TAG)) return;
        if (lastValidDirection == null) return;

        int x = guiGraphics.guiWidth() / 2;
        int y = guiGraphics.guiHeight() * 2 / 3;
        float diff = AngleHelper.getShortestAngleDiff(
                mc.gameRenderer.getMainCamera().getYRot(), lastValidDirection.toYRot());
        float snappedAngle = 22.5f * Math.round(diff / 22.5f);
        PoseStack poseStack = guiGraphics.pose();
        poseStack.pushPose();
        poseStack.translate(x, y - 9, 0);
        poseStack.scale(0.925f, 0.925f, 1);
        RenderUtils.directionArrow(poseStack, 0, 0, 1, canChangeDirection ? 0xffffff : ModColors.ORANGE, snappedAngle);
        poseStack.popPose();

        Direction approach = path.getJunctionDirection();
        Component exit = lastValidDirection == approach ? STRAIGHT
                : lastValidDirection == approach.getCounterClockWise() ? LEFT : RIGHT;
        guiGraphics.drawCenteredString(mc.font, exit, x, y + 1, 0xffffff);
        if (!canChangeDirection) {
            guiGraphics.drawCenteredString(mc.font, FORCED, x, y + 12, 0xffffff);
        }
    }
}
