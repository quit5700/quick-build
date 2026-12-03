package cn.quit5700.buildingwand.client;

import cn.quit5700.buildingwand.network.WandNetworking;
import cn.quit5700.buildingwand.logic.MoveWandFlow;
import cn.quit5700.buildingwand.logic.MoveWandFlow.Stage;
import cn.quit5700.buildingwand.registry.ModItems;
import cn.quit5700.buildingwand.util.ShapeBuilder;
import cn.quit5700.buildingwand.util.ShapeMode;
import cn.quit5700.buildingwand.util.WandStackData;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.event.client.player.ClientPreAttackCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class ClientWandController {
    private static final double MAX_DISTANCE = 4.0D;
    private static final double AIR_PREVIEW_DISTANCE = 4.0D;

    private static boolean wasAttacking;
    private static boolean wasUsing;
    private static boolean wasUp;
    private static boolean wasDown;
    private static boolean wasLeft;
    private static boolean wasRight;

    private static BuildingDrawing buildingDrawing;
    private static BlockPos buildingPointFirst;
    private static ShapeMode buildingPointMode;
    private static PendingShape pendingBuilding;

    private static cn.quit5700.buildingwand.logic.DeleteBox moveOutline;
    public static cn.quit5700.buildingwand.logic.DeleteBox moveOutline(){return moveOutline;}
    public static boolean moveOutlineBlue(){return moveStage==Stage.MOVE_PREVIEW;}
    private static BlockPos moveWheelOffset = BlockPos.ZERO;
    private static Stage moveStage = Stage.IDLE;
    private static BlockPos moveFirst;
    private static BlockPos moveSecond;
    private static List<BlockPos> moveSource = List.of();
    private static List<BlockPos> moveVisibleSource = List.of();
    private static PendingMove pendingMove;
    private static boolean hasMoveMemory;
    private static boolean wasHoldingMoveWand;
    private static boolean moveMemoryQueryPending;

    private static final cn.quit5700.buildingwand.logic.WandRightClick RIGHT_CLICK =
            new cn.quit5700.buildingwand.logic.WandRightClick();

    private ClientWandController() {
    }

    public static void register() {
        ClientPreAttackCallback.EVENT.register((client, player, clickCount) -> {
            if (player.getMainHandItem().getItem() instanceof cn.quit5700.light.item.RedstoneEnergyConnectorItem) return true;
            ItemStack stack = player.getMainHandItem();
            return stack.is(ModItems.BUILDING_WAND) || stack.is(ModItems.MOVE_WAND) || stack.is(ModItems.DELETE_WAND);
        });
        ClientTickEvents.END_CLIENT_TICK.register(ClientWandController::tick);
    }

    public static void onMoveSelectionResult(boolean accepted) {
        if (moveStage != Stage.CAPTURE_PENDING) {
            return;
        }
        if (!accepted) {
            hasMoveMemory = false;
            moveStage = Stage.SELECTION_ADJUSTING;
            refreshMoveSelectionPreview();
            return;
        }
        var client=Minecraft.getInstance();
        if(client.player!=null)client.player.displayClientMessage(Component.translatable("aux.q5.move_next"),false);
        rebuildMoveSource();
        hasMoveMemory = true;
        startMovePositioning(moveFirst);
    }

    public static void onMoveExecutionResult(boolean completed) {
        if (moveStage != Stage.EXECUTE_PENDING) {
            return;
        }
        if (completed) {
            resetMoveClientState();
            return;
        }
        moveStage = Stage.DESTINATION_LOCKED;
        refreshMovePreview();
    }

    public static void onMoveMemory(boolean available, BlockPos first, BlockPos second) {
        Minecraft client = Minecraft.getInstance();
        moveMemoryQueryPending = false;
        if (moveStage != Stage.IDLE && moveStage != Stage.RECORDED) {
            return;
        }
        if (!available) {
            resetMoveClientState();
            return;
        }
        moveFirst = first.immutable();
        moveSecond = second.immutable();
        rebuildMoveSource();
        hasMoveMemory = true;
        pendingMove = null;
        startMovePositioning(moveFirst);
        WandPreviewState.clear();
        if (client.player != null && client.player.getMainHandItem().is(ModItems.MOVE_WAND)) {
            client.player.displayClientMessage(Component.translatable("text.quick_build.029"),true);
        }
    }

    private static void tick(Minecraft client) {
        if(client.player!=null && client.player.getMainHandItem().is(ModItems.DELETE_WAND)
                && cn.quit5700.light.client.AreaSelectionClient.isSelecting()) {
            cn.quit5700.light.client.AreaSelectionClient.cancelForDeletionWand();
        }
        if(cn.quit5700.light.client.AreaSelectionClient.isSelecting()) {
            DeleteWandClient.inactive(client);
            wasAttacking=client.options.keyAttack.isDown();wasUsing=client.options.keyUse.isDown();
            return;
        }
        if (client.player == null || client.level == null) {
            DeleteWandClient.inactive(client);
            WandPreviewState.clear();
            wasAttacking = false;
            wasUsing = false;
            wasHoldingMoveWand = false;
            RIGHT_CLICK.update(null, false, System.nanoTime());
            return;
        }

        ItemStack stack = client.player.getMainHandItem();
        boolean wandWithLocalInput = stack.is(ModItems.BUILDING_WAND) || stack.is(ModItems.MOVE_WAND) || stack.is(ModItems.DELETE_WAND);
        boolean interact = wandWithLocalInput && client.mouseHandler.isMouseGrabbed();
        var rightAction = RIGHT_CLICK.update(interact ? stack : null,
                client.options.keyUse.isDown() && !wasUsing, System.nanoTime());
        boolean singleRight = rightAction == cn.quit5700.buildingwand.logic.WandRightClick.Action.SINGLE;
        boolean resetRight = rightAction == cn.quit5700.buildingwand.logic.WandRightClick.Action.RESET;
        if(stack.is(ModItems.BUILDING_WAND)){
            HitResult buildHit=client.player.pick(MAX_DISTANCE,0.0F,false);
            BlockPos hitPos=buildHit instanceof BlockHitResult bh&&buildHit.getType()==HitResult.Type.BLOCK?bh.getBlockPos():null;
            BuildWandClient.tick(client,buildingTarget(client,buildHit),hitPos,client.options.keyAttack.isDown()&&!wasAttacking,singleRight,client.options.keyShift.isDown(),resetRight);
            DeleteWandClient.inactive(client);wasAttacking=client.options.keyAttack.isDown();wasUsing=client.options.keyUse.isDown();return;
        }
        BuildWandClient.inactive();
        if (stack.is(ModItems.DELETE_WAND)) {
            HitResult hit = client.player.pick(MAX_DISTANCE, 0.0F, false);
            BlockPos target = hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK
                    ? block.getBlockPos() : BlockPos.containing(client.player.getEyePosition().add(client.player.getLookAngle().scale(AIR_PREVIEW_DISTANCE)));
            DeleteWandClient.tick(client, target, client.options.keyAttack.isDown() && !wasAttacking, singleRight || resetRight);
            wasAttacking = client.options.keyAttack.isDown();
            wasUsing = client.options.keyUse.isDown();
            return;
        }
        DeleteWandClient.inactive(client);
        boolean buildingWand = stack.is(ModItems.BUILDING_WAND);
        boolean moveWand = stack.is(ModItems.MOVE_WAND);
        if (moveWand && !wasHoldingMoveWand) {
            moveMemoryQueryPending = true;
            cn.quit5700.buildingwand.client.LegacyWandClientPackets.send(new WandNetworking.QueryMoveMemoryPayload());
        }
        boolean attacking = client.options.keyAttack.isDown();
        boolean attackPressed = attacking && !wasAttacking;
        boolean attackReleased = !attacking && wasAttacking;
        boolean using = client.options.keyUse.isDown();
        boolean usePressed = using && !wasUsing;
        boolean shift = client.options.keyShift.isDown();
        boolean ctrl = controlDown(client);
        boolean alt = altDown(client);

        HitResult hit = client.player.pick(MAX_DISTANCE, 0.0F, false);
        BlockPos selectionTarget = selectionTarget(client, hit);
        BlockPos buildingTarget = buildingTarget(client, hit);

        if (buildingWand) {
            tickBuildingWand(client, attackPressed, attackReleased, attacking, usePressed,
                    shift, ctrl, alt, hit, buildingTarget);
        } else if (moveWand) {
            if (resetRight) {
                cn.quit5700.buildingwand.client.LegacyWandClientPackets.send(new WandNetworking.CancelMoveSelectionPayload());
                resetMoveClientState();
            } else {
                tickMoveWand(client, attackPressed, singleRight, shift, ctrl, selectionTarget);
            }
        } else if (stack.is(ModItems.AUX_WAND)) {
            var point=cn.quit5700.buildingwand.aux.AuxClient.selectionPoint(client);
            if(point==null)WandPreviewState.clear();else WandPreviewState.set(List.of(point),WandPreviewState.PreviewColor.WHITE);
        } else if (stack.getItem() instanceof cn.quit5700.light.item.RedstoneEnergyConnectorItem) {
            var selected = cn.quit5700.light.item.RedstoneEnergyConnectorItem.readSelection(stack);
            if (selected == null || !selected.world().equals(client.level.dimension().location().toString())) {
                WandPreviewState.clear();
            } else {
                WandPreviewState.set(List.of(selected.pos()),WandPreviewState.PreviewColor.BLUE);
                if (hit instanceof BlockHitResult block && hit.getType()==HitResult.Type.BLOCK
                        && !block.getBlockPos().equals(selected.pos())
                        && cn.quit5700.light.item.RedstoneEnergyConnectorItem.canConnect(client.level.getBlockState(block.getBlockPos()).getBlock())) {
                    String hint=cn.quit5700.light.item.RedstoneEnergyConnectorItem.linked(stack,block.getBlockPos())
                            ? "qb.connector.disconnect_hint" : "qb.connector.connect_hint";
                    client.player.displayClientMessage(Component.translatable(hint),true);
                }
            }
        } else {
            WandPreviewState.clear();
            buildingDrawing = null;
        }

        if (buildingWand || moveWand) {
            tickAdjustmentKeys(client, buildingWand, moveWand, shift, ctrl, alt);
        } else {
            resetArrowEdges(client);
        }

        wasAttacking = attacking;
        wasUsing = using;
        wasHoldingMoveWand = moveWand;
    }

    private static void tickBuildingWand(
            Minecraft client,
            boolean attackPressed,
            boolean attackReleased,
            boolean attacking,
            boolean usePressed,
            boolean shift,
            boolean ctrl,
            boolean alt,
            HitResult hit,
            BlockPos target
    ) {
        if (usePressed && shift) {
            cancelBuildingSelection();
            return;
        }
        if (pendingBuilding != null) {
            refreshBuildingPreview();
            if (attackPressed && !alt) {
                cn.quit5700.buildingwand.client.LegacyWandClientPackets.send(new WandNetworking.PlaceShapePayload(
                        pendingBuilding.first(), pendingBuilding.second(), pendingBuilding.mode()));
                pendingBuilding = null;
                WandPreviewState.clear();
            }
            return;
        }

        if (attackPressed && alt) {
            if (hit instanceof BlockHitResult blockHit && hit.getType() == HitResult.Type.BLOCK) {
                BlockPos selectedPos = blockHit.getBlockPos();
                BlockState state = client.level.getBlockState(selectedPos);
                if (!state.isAir()) {
                    WandStackData.setSelectedBlock(client.player.getMainHandItem(), state.getBlock());
                    cn.quit5700.buildingwand.client.LegacyWandClientPackets.send(new WandNetworking.SelectBlockPayload(selectedPos));
                }
            }
            buildingDrawing = null;
            return;
        }

        if (attackPressed) {
            ShapeMode dragMode = ctrl ? ShapeMode.SOLID : shift ? ShapeMode.PLANE : ShapeMode.SOLID;
            buildingDrawing = new BuildingDrawing(
                    target, target, dragMode, buildingPointFirst, buildingPointMode);
        }

        if (attacking && buildingDrawing != null) {
            buildingDrawing = buildingDrawing.withCurrent(target);
            BlockPos previewFirst = buildingDrawing.pointFirst() == null
                    ? buildingDrawing.start() : buildingDrawing.pointFirst();
            ShapeMode previewMode = buildingDrawing.pointMode() == null
                    ? buildingDrawing.dragMode() : buildingDrawing.pointMode();
            List<BlockPos> positions = ShapeBuilder.between(previewFirst, buildingDrawing.current(), previewMode);
            WandPreviewState.set(positions, buildingPreviewColor(positions));
            return;
        }

        if (attackReleased && buildingDrawing != null) {
            finishBuildingGesture(client, shift, ctrl);
            return;
        }

        if (buildingPointFirst != null && buildingPointMode != null) {
            List<BlockPos> positions = ShapeBuilder.between(buildingPointFirst, target, buildingPointMode);
            WandPreviewState.set(positions, buildingPreviewColor(positions));
            return;
        }

        Block selected = WandStackData.selectedBlock(client.player.getMainHandItem());
        if (selected == Blocks.AIR) {
            WandPreviewState.clear();
            return;
        }
        List<BlockPos> single = List.of(target);
        WandPreviewState.set(single, buildingPreviewColor(single));
    }

    private static void finishBuildingGesture(Minecraft client, boolean shift, boolean ctrl) {
        BuildingDrawing drawing = buildingDrawing;
        buildingDrawing = null;
        boolean dragged = !drawing.start().equals(drawing.current());

        if (drawing.pointFirst() != null && drawing.pointMode() != null) {
            pendingBuilding = new PendingShape(drawing.pointFirst(), drawing.current(), drawing.pointMode());
            buildingPointFirst = null;
            buildingPointMode = null;
            refreshBuildingPreview();
            return;
        }

        if (dragged) {
            pendingBuilding = new PendingShape(drawing.start(), drawing.current(), drawing.dragMode());
            buildingPointFirst = null;
            buildingPointMode = null;
            refreshBuildingPreview();
            return;
        }

        if (ctrl) {
            buildingPointFirst = drawing.current();
            buildingPointMode = ShapeMode.HOLLOW;
            refreshBuildingPointPreview();
            return;
        }
        if (shift) {
            buildingPointFirst = drawing.current();
            buildingPointMode = ShapeMode.SOLID;
            refreshBuildingPointPreview();
            return;
        }

        cn.quit5700.buildingwand.client.LegacyWandClientPackets.send(new WandNetworking.PlaceSinglePayload(drawing.current()));
    }

    public static boolean scrollBuild(double amount) {
        Minecraft client=Minecraft.getInstance();
        if(client.player==null)return false;
        if(client.player.getMainHandItem().is(ModItems.BUILDING_WAND))return BuildWandClient.scroll(client,amount);
        return client.player.getMainHandItem().is(ModItems.DELETE_WAND)&&DeleteWandClient.scroll(client,amount);
    }

    public static boolean consumeDeleteScroll(double amount) {
        Minecraft client = Minecraft.getInstance();
        if (amount == 0 || client.screen != null || client.player == null
                || !client.player.getMainHandItem().is(ModItems.DELETE_WAND)) return false;
        DeleteWandClient.scroll(client, amount);
        return true;
    }

    public static boolean scrollMove(double amount) {
        Minecraft client = Minecraft.getInstance();
        if (amount == 0 || client.screen != null || client.player == null
                || !client.player.getMainHandItem().is(ModItems.MOVE_WAND)) return false;
        Vec3 look = client.player.getLookAngle();
        Vec3 eye = client.player.getEyePosition();
        var geometry = new double[]{look.x, look.y, look.z};
        int axis = cn.quit5700.buildingwand.logic.SelectionWheel.axis(look.x, look.y, look.z);
        int steps = (int)Math.min(64, Math.max(1, Math.round(Math.abs(amount))));
        int delta = (geometry[axis] >= 0 ? steps : -steps) * (amount > 0 ? 1 : -1);
        if (!hasMoveMemory && (moveStage == Stage.IDLE || moveStage == Stage.FIRST_POINT)) {
            moveWheelOffset = offsetAxis(moveWheelOffset, axis, delta);
            return true;
        }
        if (moveStage == Stage.SELECTION_ADJUSTING && moveFirst != null && moveSecond != null) {
            int[] a = {moveFirst.getX(),moveFirst.getY(),moveFirst.getZ()};
            int[] b = {moveSecond.getX(),moveSecond.getY(),moveSecond.getZ()};
            int[] low = new int[3], high = new int[3];
            for (int i = 0; i < 3; i++) { low[i]=Math.min(a[i],b[i]); high[i]=Math.max(a[i],b[i]); }
            int face = cn.quit5700.buildingwand.logic.SelectionWheel.face(new double[]{eye.x,eye.y,eye.z}, geometry, low, high);
            if (face >= 0) {
                int normal = face / 2;
                int shift = (geometry[normal] >= 0 ? steps : -steps) * (amount > 0 ? 1 : -1);
                boolean lowSide = face % 2 == 0;
                if (lowSide) low[normal] = Math.min(high[normal], low[normal] + shift);
                else high[normal] = Math.max(low[normal], high[normal] + shift);
                for (int i = 0; i < 3; i++) {
                    boolean forward = a[i] <= b[i];
                    a[i] = forward ? low[i] : high[i];
                    b[i] = forward ? high[i] : low[i];
                }
                moveFirst = new BlockPos(a[0],a[1],a[2]);
                moveSecond = new BlockPos(b[0],b[1],b[2]);
                refreshMoveSelectionPreview();
            }
            return true;
        }
        if (moveStage == Stage.DESTINATION_LOCKED && pendingMove != null) {
            var visible = WandPreviewState.positions();
            if (visible.isEmpty()) return true;
            int[] low = {Integer.MAX_VALUE,Integer.MAX_VALUE,Integer.MAX_VALUE};
            int[] high = {Integer.MIN_VALUE,Integer.MIN_VALUE,Integer.MIN_VALUE};
            for (BlockPos pos : visible) {
                int[] xyz = {pos.getX(),pos.getY(),pos.getZ()};
                for (int i=0;i<3;i++){low[i]=Math.min(low[i],xyz[i]);high[i]=Math.max(high[i],xyz[i]);}
            }
            if(cn.quit5700.buildingwand.logic.SelectionWheel.face(new double[]{eye.x,eye.y,eye.z},geometry,low,high)>=0){
                pendingMove = pendingMove.move(axis==0?delta:0,axis==1?delta:0,axis==2?delta:0);
                refreshMovePreview();
            }
            return true;
        }
        return true;
    }

    private static BlockPos offsetAxis(BlockPos base,int axis,int delta) {
        return base.offset(axis==0?delta:0,axis==1?delta:0,axis==2?delta:0);
    }

    private static void tickMoveWand(
            Minecraft client,
            boolean attackPressed,
            boolean usePressed,
            boolean shift,
            boolean ctrl,
            BlockPos target
    ) {
        if (usePressed && shift) {
            cn.quit5700.buildingwand.client.LegacyWandClientPackets.send(new WandNetworking.CancelMoveSelectionPayload());
            resetMoveClientState();
            return;
        }
        if (moveMemoryQueryPending) {
            WandPreviewState.set(List.of(target), WandPreviewState.PreviewColor.WHITE);
            return;
        }
        if (usePressed && ctrl) return;
        if (usePressed && (moveStage == Stage.FIRST_POINT || moveStage == Stage.SELECTION_ADJUSTING) && !hasMoveMemory) {
            resetMoveClientState();
            WandPreviewState.clear();
            return;
        }
        if (!hasMoveMemory && (moveStage == Stage.IDLE || moveStage == Stage.FIRST_POINT)) target = target.offset(moveWheelOffset);
        if (usePressed) {
            if (moveStage == Stage.IDLE) {
                moveWheelOffset = BlockPos.ZERO;
                target = buildingSelectionTarget(client);
            } else if (moveStage == Stage.DESTINATION_LOCKED) {
                startMovePositioning(target);
            } else if (moveStage == Stage.MOVE_PREVIEW) {
                client.setScreen(new cn.quit5700.buildingwand.aux.AuxScreens.MoveMenu());
                return;
            }
        }

        moveOutline=null;
        if (moveStage == Stage.SELECTION_ADJUSTING || moveStage == Stage.CAPTURE_PENDING) {
            refreshMoveSelectionPreview();
        } else if (moveStage == Stage.MOVE_PREVIEW && moveFirst != null && moveSecond != null) {
            pendingMove = new PendingMove(target.immutable(), 0);
            BlockPos extent = moveSecond.subtract(moveFirst);
            moveOutline = new SelectionWheelClient.Corners(target,target.offset(extent)).box();
            WandPreviewState.clear();
        } else if (moveStage == Stage.DESTINATION_LOCKED || moveStage == Stage.EXECUTE_PENDING) {
            refreshMovePreview();
        }

        if (!attackPressed) {
            if (moveStage == Stage.FIRST_POINT) {
                moveOutline=new SelectionWheelClient.Corners(moveFirst,target).box();
                WandPreviewState.set(List.of(target), WandPreviewState.PreviewColor.WHITE);
            } else if (moveStage == Stage.IDLE || moveStage == Stage.RECORDED) {
                WandPreviewState.set(List.of(target), WandPreviewState.PreviewColor.WHITE);
            }
            return;
        }

        switch (MoveWandFlow.leftAction(moveStage, hasMoveMemory, pendingMove != null)) {
            case RECORD_FIRST -> {
                moveFirst = target;
                moveWheelOffset = BlockPos.ZERO;
                moveSecond = null;
                moveStage = Stage.FIRST_POINT;
                WandPreviewState.set(List.of(moveFirst), WandPreviewState.PreviewColor.BLUE);
                client.player.displayClientMessage(Component.translatable("text.quick_build.169"),true);
                client.player.displayClientMessage(Component.translatable("text.quick_build.164"),false);
            }
            case LOCK_SELECTION -> {
                moveSecond = target;
                moveWheelOffset = BlockPos.ZERO;
                moveStage = Stage.SELECTION_ADJUSTING;
                refreshMoveSelectionPreview();
            }
            case LOCK_DESTINATION -> {
                moveStage = Stage.DESTINATION_LOCKED;
                moveOutline = null;
                refreshMovePreview();
            }
            case CAPTURE_SELECTION -> {
                moveStage = Stage.CAPTURE_PENDING;
                cn.quit5700.buildingwand.client.LegacyWandClientPackets.send(new WandNetworking.CaptureMoveSelectionPayload(moveFirst, moveSecond));
            }
            case EXECUTE_MOVE -> {
                moveStage = Stage.EXECUTE_PENDING;
                cn.quit5700.buildingwand.client.LegacyWandClientPackets.send(new WandNetworking.ExecuteMovePayload(
                        pendingMove.targetFirst(), pendingMove.rotation()));
            }
            default -> {
            }
        }
    }

    private static void tickAdjustmentKeys(
            Minecraft client, boolean buildingWand, boolean moveWand, boolean shift, boolean ctrl, boolean alt) {
        boolean up = keyDown(client, GLFW.GLFW_KEY_UP);
        boolean down = keyDown(client, GLFW.GLFW_KEY_DOWN);
        boolean left = keyDown(client, GLFW.GLFW_KEY_LEFT);
        boolean right = keyDown(client, GLFW.GLFW_KEY_RIGHT);

        if (up && !wasUp) {
            adjust(client, buildingWand, moveWand, AdjustmentKey.UP, shift, ctrl, alt);
        }
        if (down && !wasDown) {
            adjust(client, buildingWand, moveWand, AdjustmentKey.DOWN, shift, ctrl, alt);
        }
        if (left && !wasLeft) {
            adjust(client, buildingWand, moveWand, AdjustmentKey.LEFT, shift, ctrl, alt);
        }
        if (right && !wasRight) {
            adjust(client, buildingWand, moveWand, AdjustmentKey.RIGHT, shift, ctrl, alt);
        }

        wasUp = up;
        wasDown = down;
        wasLeft = left;
        wasRight = right;
    }

    private static void adjust(
            Minecraft client,
            boolean buildingWand,
            boolean moveWand,
            AdjustmentKey key,
            boolean shift,
            boolean ctrl,
            boolean alt
    ) {
        if (buildingWand && pendingBuilding != null) {
            pendingBuilding = adjustShape(client, pendingBuilding, key, shift, ctrl);
            refreshBuildingPreview();
            return;
        }

        if (!moveWand) {
            return;
        }
        if (moveStage == Stage.SELECTION_ADJUSTING) {
            PendingShape selection = new PendingShape(moveFirst, moveSecond, ShapeMode.SOLID);
            selection = adjustShape(client, selection, key, shift, ctrl);
            moveFirst = selection.first();
            moveSecond = selection.second();
            refreshMoveSelectionPreview();
            return;
        }
        if (moveStage != Stage.DESTINATION_LOCKED || pendingMove == null) {
            return;
        }

        if (alt && (key == AdjustmentKey.LEFT || key == AdjustmentKey.RIGHT)) {
            int delta = key == AdjustmentKey.RIGHT ? 1 : -1;
            pendingMove = pendingMove.rotate(delta);
            refreshMovePreview();
            return;
        }
        if (ctrl && (key == AdjustmentKey.UP || key == AdjustmentKey.DOWN)) {
            int dy = key == AdjustmentKey.UP ? 1 : -1;
            pendingMove = pendingMove.move(0, dy, 0);
            refreshMovePreview();
            return;
        }
        Direction direction = horizontalDirection(client, key);
        pendingMove = pendingMove.move(direction.getStepX(), 0, direction.getStepZ());
        refreshMovePreview();
    }

    private static PendingShape adjustShape(
            Minecraft client, PendingShape shape, AdjustmentKey key, boolean shift, boolean ctrl) {
        if (ctrl && (key == AdjustmentKey.UP || key == AdjustmentKey.DOWN)) {
            int dy = key == AdjustmentKey.UP ? 1 : -1;
            return shift ? shape.resizeSecond(0, dy, 0) : shape.move(0, dy, 0);
        }
        Direction direction = horizontalDirection(client, key);
        return shift
                ? shape.resizeSecond(direction.getStepX(), 0, direction.getStepZ())
                : shape.move(direction.getStepX(), 0, direction.getStepZ());
    }

    private static Direction horizontalDirection(Minecraft client, AdjustmentKey key) {
        Direction facing = client.player.getDirection();
        return switch (key) {
            case UP -> facing;
            case DOWN -> facing.getOpposite();
            case LEFT -> facing.getCounterClockWise();
            case RIGHT -> facing.getClockWise();
        };
    }

    private static void refreshBuildingPreview() {
        if (pendingBuilding == null) {
            return;
        }
        List<BlockPos> positions = pendingBuilding.positions();
        WandPreviewState.set(positions, buildingPreviewColor(positions));
    }

    private static void refreshBuildingPointPreview() {
        if (buildingPointFirst == null) {
            return;
        }
        WandPreviewState.set(List.of(buildingPointFirst), buildingPreviewColor(List.of(buildingPointFirst)));
    }

    private static void refreshMoveSelectionPreview() {
        if (moveFirst == null || moveSecond == null) {
            return;
        }
        moveOutline=new SelectionWheelClient.Corners(moveFirst,moveSecond).box();
        WandPreviewState.clear();
    }

    private static void refreshMovePreview() {
        if (pendingMove == null || moveSource.isEmpty()) {
            return;
        }
        double centerX = moveSource.stream().mapToInt(BlockPos::getX).average().orElse(moveFirst.getX());
        double centerZ = moveSource.stream().mapToInt(BlockPos::getZ).average().orElse(moveFirst.getZ());
        List<BlockPos> allMoved = transform(
                moveSource, moveFirst, pendingMove.targetFirst(), pendingMove.rotation(), centerX, centerZ);
        List<BlockPos> visible = moveVisibleSource.isEmpty() ? allMoved
                : transform(moveVisibleSource, moveFirst, pendingMove.targetFirst(), pendingMove.rotation(), centerX, centerZ);
        WandPreviewState.set(visible, movePreviewColor(moveSource, allMoved));
    }

    private static void startMovePositioning(BlockPos target) {
        pendingMove = new PendingMove(target.immutable(), 0);
        moveStage = Stage.MOVE_PREVIEW;
        WandPreviewState.clear();
    }

    private static void rebuildMoveSource() {
        if (moveFirst == null || moveSecond == null) {
            moveSource = List.of();
            moveVisibleSource = List.of();
            return;
        }
        moveSource = ShapeBuilder.between(moveFirst, moveSecond, ShapeMode.SOLID);
        Minecraft client = Minecraft.getInstance();
        if (client.level == null) {
            moveVisibleSource = moveSource;
        } else {
            moveVisibleSource = moveSource.stream()
                    .filter(pos -> !client.level.getBlockState(pos).isAir())
                    .toList();
        }
    }

    private static WandPreviewState.PreviewColor buildingPreviewColor(List<BlockPos> positions) {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null || client.player == null) {
            return WandPreviewState.PreviewColor.RED;
        }
        Block selected = WandStackData.selectedBlock(client.player.getMainHandItem());
        if (selected == Blocks.AIR) {
            return WandPreviewState.PreviewColor.RED;
        }
        if (client.player.getAbilities().instabuild) {
            return WandPreviewState.PreviewColor.WHITE;
        }
        if (!targetsReplaceable(client.level, positions) || !hasSupport(client.level, positions)) {
            return WandPreviewState.PreviewColor.RED;
        }
        return countInventoryBlocks(selected) >= positions.size()
                ? WandPreviewState.PreviewColor.WHITE
                : WandPreviewState.PreviewColor.RED;
    }

    private static WandPreviewState.PreviewColor moveSelectionColor(List<BlockPos> positions) {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null) {
            return WandPreviewState.PreviewColor.RED;
        }
        for (BlockPos pos : positions) {
            if (isForbiddenMoveBlock(client.level.getBlockState(pos))) {
                return WandPreviewState.PreviewColor.RED;
            }
        }
        return WandPreviewState.PreviewColor.BLUE;
    }

    private static WandPreviewState.PreviewColor movePreviewColor(
            List<BlockPos> source, List<BlockPos> moved) {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null || client.player == null) {
            return WandPreviewState.PreviewColor.RED;
        }
        Set<BlockPos> sourceSet = new HashSet<>(source);
        boolean creative = client.player.getAbilities().instabuild;
        for (BlockPos pos : moved) {
            BlockState state = client.level.getBlockState(pos);
            if (isForbiddenMoveBlock(state)) {
                return WandPreviewState.PreviewColor.RED;
            }
            if (!creative && !sourceSet.contains(pos) && !isReplaceable(state)) {
                return WandPreviewState.PreviewColor.RED;
            }
        }
        return WandPreviewState.PreviewColor.BLUE;
    }

    private static boolean targetsReplaceable(Level level, List<BlockPos> positions) {
        for (BlockPos pos : positions) {
            if (!isReplaceable(level.getBlockState(pos))) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasSupport(Level level, List<BlockPos> positions) {
        Set<BlockPos> targets = new HashSet<>(positions);
        for (BlockPos pos : positions) {
            for (Direction direction : Direction.values()) {
                BlockPos neighbor = pos.relative(direction);
                if (!targets.contains(neighbor) && !isReplaceable(level.getBlockState(neighbor))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isReplaceable(BlockState state) {
        return state.isAir() || state.canBeReplaced();
    }

    private static boolean isForbiddenMoveBlock(BlockState state) {
        Block block = state.getBlock();
        return block == Blocks.BEDROCK
                || block == Blocks.COMMAND_BLOCK
                || block == Blocks.REPEATING_COMMAND_BLOCK
                || block == Blocks.CHAIN_COMMAND_BLOCK
                || block == Blocks.BARRIER
                || block == Blocks.STRUCTURE_BLOCK
                || block == Blocks.STRUCTURE_VOID
                || block == Blocks.JIGSAW;
    }

    private static int countInventoryBlocks(Block block) {
        Minecraft client = Minecraft.getInstance();
        int count = 0;
        for (int slot = 0; slot < client.player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = client.player.getInventory().getItem(slot);
            if (stack.getItem() instanceof BlockItem blockItem && blockItem.getBlock() == block) {
                count += stack.getCount();
            }
        }
        return count;
    }

    private static BlockPos selectionTarget(Minecraft client, HitResult hit) {
        if (hit instanceof BlockHitResult blockHit && hit.getType() == HitResult.Type.BLOCK) {
            return blockHit.getBlockPos();
        }
        return airPoint(client);
    }

    public static BlockPos buildingSelectionTarget(Minecraft client) {
        return buildingTarget(client,client.player.pick(MAX_DISTANCE,0.0F,false));
    }

    private static BlockPos buildingTarget(Minecraft client, HitResult hit) {
        return selectionTarget(client, hit);
    }

    public static BlockPos airPoint(Minecraft client) {
        Vec3 eye = client.player.getEyePosition(0.0F);
        Vec3 view = client.player.getViewVector(0.0F);
        return BlockPos.containing(eye.add(view.scale(AIR_PREVIEW_DISTANCE)));
    }

    private static List<BlockPos> transform(
            List<BlockPos> source, BlockPos sourceFirst, BlockPos targetFirst, int rotation) {
        double centerX = source.stream().mapToInt(BlockPos::getX).average().orElse(sourceFirst.getX());
        double centerZ = source.stream().mapToInt(BlockPos::getZ).average().orElse(sourceFirst.getZ());
        return transform(source, sourceFirst, targetFirst, rotation, centerX, centerZ);
    }

    private static List<BlockPos> transform(
            List<BlockPos> source,
            BlockPos sourceFirst,
            BlockPos targetFirst,
            int rotation,
            double centerX,
            double centerZ
    ) {
        BlockPos rotatedFirst = rotateAroundCenter(sourceFirst, centerX, centerZ, rotation);
        int dx = targetFirst.getX() - rotatedFirst.getX();
        int dy = targetFirst.getY() - rotatedFirst.getY();
        int dz = targetFirst.getZ() - rotatedFirst.getZ();
        return source.stream()
                .map(pos -> rotateAroundCenter(pos, centerX, centerZ, rotation).offset(dx, dy, dz))
                .toList();
    }

    private static BlockPos rotateAroundCenter(BlockPos pos, double centerX, double centerZ, int rotation) {
        double dx = pos.getX() - centerX;
        double dz = pos.getZ() - centerZ;
        double rotatedX = dx;
        double rotatedZ = dz;
        for (int i = 0; i < (rotation & 3); i++) {
            double nextX = -rotatedZ;
            double nextZ = rotatedX;
            rotatedX = nextX;
            rotatedZ = nextZ;
        }
        return new BlockPos(
                (int) Math.round(centerX + rotatedX),
                pos.getY(),
                (int) Math.round(centerZ + rotatedZ));
    }

    private static void cancelBuildingSelection() {
        buildingDrawing = null;
        buildingPointFirst = null;
        buildingPointMode = null;
        pendingBuilding = null;
        WandPreviewState.clear();
    }

    private static void resetMoveClientState() {
        moveStage = Stage.IDLE;
        moveOutline=null;
        moveWheelOffset = BlockPos.ZERO;
        moveFirst = null;
        moveSecond = null;
        moveSource = List.of();
        moveVisibleSource = List.of();
        pendingMove = null;
        hasMoveMemory = false;
        moveMemoryQueryPending = false;
        WandPreviewState.clear();
    }

    private static boolean controlDown(Minecraft client) {
        return keyDown(client, GLFW.GLFW_KEY_LEFT_CONTROL)
                || keyDown(client, GLFW.GLFW_KEY_RIGHT_CONTROL);
    }

    private static boolean altDown(Minecraft client) {
        return keyDown(client, GLFW.GLFW_KEY_LEFT_ALT)
                || keyDown(client, GLFW.GLFW_KEY_RIGHT_ALT);
    }

    private static boolean keyDown(Minecraft client, int key) {
        return GLFW.glfwGetKey(client.getWindow().getWindow(), key) == GLFW.GLFW_PRESS;
    }

    private static void resetArrowEdges(Minecraft client) {
        wasUp = keyDown(client, GLFW.GLFW_KEY_UP);
        wasDown = keyDown(client, GLFW.GLFW_KEY_DOWN);
        wasLeft = keyDown(client, GLFW.GLFW_KEY_LEFT);
        wasRight = keyDown(client, GLFW.GLFW_KEY_RIGHT);
    }

    private enum AdjustmentKey {
        UP,
        DOWN,
        LEFT,
        RIGHT
    }

    private record BuildingDrawing(
            BlockPos start,
            BlockPos current,
            ShapeMode dragMode,
            BlockPos pointFirst,
            ShapeMode pointMode
    ) {
        private BuildingDrawing withCurrent(BlockPos newCurrent) {
            return new BuildingDrawing(start, newCurrent, dragMode, pointFirst, pointMode);
        }
    }

    private record PendingShape(BlockPos first, BlockPos second, ShapeMode mode) {
        private List<BlockPos> positions() {
            return ShapeBuilder.between(first, second, mode);
        }

        private PendingShape move(int dx, int dy, int dz) {
            return new PendingShape(first.offset(dx, dy, dz), second.offset(dx, dy, dz), mode);
        }

        private PendingShape resizeSecond(int dx, int dy, int dz) {
            return new PendingShape(first, second.offset(dx, dy, dz), mode);
        }
    }

    private record PendingMove(BlockPos targetFirst, int rotation) {
        private PendingMove move(int dx, int dy, int dz) {
            return new PendingMove(targetFirst.offset(dx, dy, dz), rotation);
        }

        private PendingMove rotate(int delta) {
            return new PendingMove(targetFirst, (rotation + delta) & 3);
        }
    }
}
