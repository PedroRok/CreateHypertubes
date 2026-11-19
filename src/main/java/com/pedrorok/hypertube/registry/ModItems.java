package com.pedrorok.hypertube.registry;

import com.pedrorok.hypertube.HypertubeMod;
import com.pedrorok.hypertube.items.TubeAttachmentItem;
import com.simibubi.create.foundation.data.CreateRegistrate;
import com.tterrag.registrate.util.entry.ItemEntry;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * @author Rok, Pedro Lucas nmm. Created on 19/11/2025
 * @project Create Hypertube
 */
public class ModItems {

    private static final CreateRegistrate REGISTRATE = HypertubeMod.get();

    public static final ItemEntry<Item> HYPERTUBE_FUNNEL = REGISTRATE.<Item>item("hypertube_funnel", properties -> new Item(properties) {
        @Override
        public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
            super.appendHoverText(stack, level, tooltip, flag);
            tooltip.add(Component.translatable("item.create_hypertube.hypertube_funnel.tooltip.recipe")
                    .withStyle(ChatFormatting.GRAY));
            tooltip.add(Component.translatable("item.create_hypertube.hypertube_funnel.tooltip.placement")
                    .withStyle(ChatFormatting.GRAY));
        }
    })
            .model((ctx, prov) -> {})
            .register();

    public static final ItemEntry<TubeAttachmentItem> REDSTONE_DETECTOR = REGISTRATE.item("redstone_detector_tube_attachment", (properties) -> new TubeAttachmentItem("redstone_input", properties))
            .model((ctx, prov) -> {})
            .register();

    public static final ItemEntry<TubeAttachmentItem> TUBE_SCANNER = REGISTRATE.item("tube_scanner_attachment", (properties) -> new TubeAttachmentItem("tube_scanner", properties))
            .model((ctx, prov) -> {})
            .register();

    public static final ItemEntry<Item> TUBE_SCANNER_UNFINISHED = REGISTRATE.item("tube_scanner_unfinished", Item::new)
            .model((ctx, prov) -> {})
            .register();

    public static void register() {
    }
}
