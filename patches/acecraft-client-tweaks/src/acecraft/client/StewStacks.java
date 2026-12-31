package acecraft.client;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.ModifyDefaultComponentsEvent;

/** Stews and soups stack to 16, like honey bottles; the game itself hands the bowls back. The same class is in the server and the player add-on: change both together. */
final class StewStacks {
    private static final int SIZE = 16;

    static void register(IEventBus bus) {
        bus.addListener(ModifyDefaultComponentsEvent.class, e -> {
            for (Item i : new Item[] { Items.MUSHROOM_STEW, Items.BEETROOT_SOUP, Items.RABBIT_STEW, Items.SUSPICIOUS_STEW }) e.modify(i, (parts, all, item) -> parts.set(DataComponents.MAX_STACK_SIZE, SIZE));
        });
    }
}
