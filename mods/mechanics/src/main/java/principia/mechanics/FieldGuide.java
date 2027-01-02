package principia.mechanics;

import principia.Wrench;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WrittenBookContent;

/** Vanilla book, usable offline and readable without a custom screen. */
final class FieldGuide {
    private FieldGuide() {}
    private static final List<String> PAGES=List.of(
        "工坊 01  /  开机\n\n拿试验轧机搭建图，右键平地。留出东西 5 格、南北 3 格、高 2 格。\n\n西端是动力源。空手右键银色轧辊，确认辊隙为 20 mm。",
        "工坊 02  /  第一块板\n\n在面板选热钢坯并送入一件。也可手持钢坯点轧辊。\n\n25 mm 的坯料轧到 20 mm，长度从 1 m 增到 1.25 m。拾起整张板，看看质量变了没有。",
        "工坊 03  /  让它停下\n\n空机设 10 mm。拿观察扳手潜行右键电机，切到 10 kN·m。再送一块热钢坯。\n\n电机接着却转不动？用扳手点辊，找出扭矩缺口。",
        "工坊 04  /  排障\n\n扳手潜行点电机切到 60 kN·m，工件会继续走。也可退料，先轧到 20 再轧到 10。\n\n出口堵塞就清障。潜行空手点辊可退料。跨区块暂停时检查轴端和邻区块。",
        "工坊 05  /  定尺\n\n把手动剪板器放背包。主手拿 20 mm、长 1250 mm 的板右键空气。\n\n设 500 mm，剪两次。检查两张标准板和一件 250 mm 余料的总质量。",
        "工坊 06  /  测功\n\n潜行放置无级变速试车台搭建图。空手点东端负载台，依次试 0、20、60 kN·m。\n\n潜行空手点它查看功率。堵转时有扭矩，为什么没有功率？"
    );

    static ItemStack book() {
        ItemStack book=new ItemStack(Items.WRITTEN_BOOK);
        var pages=PAGES.stream().map(s->Filterable.<Component>passThrough(Component.literal(s))).toList();
        book.set(DataComponents.WRITTEN_BOOK_CONTENT,new WrittenBookContent(
                Filterable.passThrough("第一块钢板"),"PRINCIPIA",0,pages,true));
        return book;
    }

    static void give(Player player) {
        var book=book();
        if (player.getInventory().contains(book)) Wrench.say(player,"背包中已有《第一块钢板》。");
        else if (!player.getInventory().add(book)) Wrench.say(player,"请先腾出一个背包格。");
        else Wrench.say(player,"已领取《第一块钢板》，手持书本右键阅读。");
    }
}
