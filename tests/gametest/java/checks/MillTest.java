package checks;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@Mod("principia_test")
@GameTestHolder("principia_test")
@PrefixGameTestTemplate(false)
public final class MillTest {
    public MillTest() {
        // Installed server libraries skip NeoForge dev-only annotation discovery.
        if (net.neoforged.fml.loading.FMLLoader.isProduction() && Boolean.getBoolean("neoforge.gameTestServer")) {
            String profile = System.getProperty("principia.test.profile", "all");
            String restart = System.getProperty("principia.test.restart", "");
            if (!java.util.Set.of("", "write", "read").contains(restart)) {
                throw new IllegalArgumentException("Unknown restart pass: " + restart);
            }
            if (profile.equals("all")) {
                net.minecraft.gametest.framework.GameTestRegistry.register(MillTest.class);
            } else {
                var samples = switch (profile) {
                    case "foundation" -> java.util.List.of("foundationTools");
                    case "mechanics" -> restart.isEmpty() ? java.util.List.of("foundationTools", "firstPlate")
                            : java.util.List.of("foundationTools", "firstPlate", "multiStandStrip");
                    case "optics" -> java.util.List.of("foundationTools", "opticalTelemetry");
                    default -> throw new IllegalArgumentException("Unknown installation: " + profile);
                };
                for (String sample : samples) {
                    try {
                        net.minecraft.gametest.framework.GameTestRegistry.register(
                                MillTest.class.getMethod(sample, GameTestHelper.class));
                    } catch (NoSuchMethodException e) {
                        throw new IllegalStateException(e);
                    }
                }
            }
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                    (net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) ->
                            net.minecraft.gametest.framework.GameTestTicker.SINGLETON.tick());
        }
    }
    static Item item(String name) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("principia",name));
    }
    static void use(Player p, BlockPos pos, String name, boolean sneak) {
        p.setShiftKeyDown(sneak);
        p.setItemInHand(InteractionHand.MAIN_HAND,name==null ? ItemStack.EMPTY : new ItemStack(item(name)));
        var hit = new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false);
        if (name == null) p.level().getBlockState(pos).useWithoutItem(p.level(),p,hit);
        else p.getMainHandItem().useOn(new UseOnContext(p,InteractionHand.MAIN_HAND,hit));
    }
    static void openShear(Player p,ItemStack stack) {
        p.setItemInHand(InteractionHand.MAIN_HAND,stack);
        stack.use(p.level(),p,InteractionHand.MAIN_HAND);
    }
    static double speed(ServerLevel level,BlockPos p) {
        return level.getBlockEntity(p).getUpdateTag(level.registryAccess()).getDouble("omega");
    }
    static int drops(ServerLevel level,BlockPos center,String name) {
        return level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                new net.minecraft.world.phys.AABB(center).inflate(3),e -> e.isAlive() && e.getItem().is(item(name)))
                .stream().mapToInt(e -> e.getItem().getCount()).sum();
    }
    private static final String[] MODULES={"identification_module","kinematics_module","dynamics_module","structure_module","optical_module"};
    private static ItemStack fullGoggles() {
        var stack=new ItemStack(item("engineer_goggles"));
        var parts=java.util.Arrays.stream(MODULES).map(id->new ItemStack(item(id))).toList();
        stack.set(net.minecraft.core.component.DataComponents.CONTAINER,net.minecraft.world.item.component.ItemContainerContents.fromItems(parts));
        return stack;
    }
    private static void equip(GameTestHelper h,net.minecraft.server.level.ServerPlayer p) {
        var inv=p.getInventory();
        inv.clearContent();
        inv.selected=0;
        var glasses=new ItemStack(item("engineer_goggles"));
        p.setItemInHand(InteractionHand.MAIN_HAND,glasses);
        p.setShiftKeyDown(true);
        glasses.use(p.level(),p,InteractionHand.MAIN_HAND);
        var menu=p.containerMenu;
        h.assertTrue(menu!=p.inventoryMenu && menu.stillValid(p) && !menu.clickMenuButton(p,0),"Empty goggles menu");
        for(int i=0;i<MODULES.length;i++) {
            inv.setItem(i+10,new ItemStack(item(MODULES[i])));
            int cmd=(((1<<i)-1)<<3)|i;
            h.assertTrue(menu.clickMenuButton(p,cmd) && inv.getItem(i+10).isEmpty() && !menu.clickMenuButton(p,cmd),"Module install / stale command "+i);
        }
        for(int i=1;i<inv.items.size();i++) inv.setItem(i,new ItemStack(Blocks.STONE,64));
        h.assertTrue(!menu.clickMenuButton(p,249) && ItemStack.matches(glasses,fullGoggles()),"Full pack lost a module");
        inv.setItem(2,ItemStack.EMPTY);
        h.assertTrue(menu.clickMenuButton(p,249) && inv.getItem(2).is(item(MODULES[1])),"Module removal");
        h.assertTrue(menu.clickMenuButton(p,233) && ItemStack.matches(glasses,fullGoggles()),"Reinstall damaged another socket");
        p.setItemInHand(InteractionHand.MAIN_HAND,glasses.copy());
        h.assertTrue(!menu.stillValid(p) && !menu.clickMenuButton(p,248),"Menu edited another pair");
        p.setItemInHand(InteractionHand.MAIN_HAND,glasses);
        p.closeContainer(); p.setShiftKeyDown(false);
        p.gameMode.useItem(p,p.level(),glasses,InteractionHand.MAIN_HAND);
        h.assertTrue(p.getMainHandItem().isEmpty() && ItemStack.matches(p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD),fullGoggles()),"Creative equip copied or lost goggles");
    }
    @GameTest(template="empty",templateNamespace="principia_test",timeoutTicks=60)
    public static void foundationTools(GameTestHelper h) {
        String profile = System.getProperty("principia.test.profile", "all");
        h.assertTrue(item("wrench") != net.minecraft.world.item.Items.AIR, "Missing wrench");
        for (String subject : java.util.List.of("mechanics", "optics")) {
            boolean expected = profile.equals("all") || profile.equals(subject);
            boolean installed = net.neoforged.fml.ModList.get().isLoaded("principia_" + subject);
            boolean registered = item(subject.equals("mechanics") ? "shaft" : "optical_source") != net.minecraft.world.item.Items.AIR;
            h.assertTrue(expected == installed && installed == registered, "Unexpected registration: " + subject);
        }
        var player = h.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.CREATIVE);
        equip(h, player);
        String pass = System.getProperty("principia.test.restart", "");
        if (!pass.isEmpty()) {
            var level = h.getLevel();
            // Outside the template: GameTest clears its own structure between runs.
            var store = new BlockPos(-32408, 128, -32408);
            level.getChunkAt(store);
            if (pass.equals("write")) {
                h.assertTrue(level.isEmptyBlock(store), "Goggles fixture occupied");
                level.setBlockAndUpdate(store, Blocks.CHEST.defaultBlockState());
                var box = (net.minecraft.world.level.block.entity.ChestBlockEntity) level.getBlockEntity(store);
                box.setItem(0, player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).copy());
            }
            h.assertTrue(level.getBlockEntity(store) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity box
                    && ItemStack.matches(fullGoggles(), box.getItem(0)), "Goggles sockets changed: " + pass);
            System.out.println("PRINCIPIA RESTART: five goggles sockets " + pass);
        }
        h.succeed();
    }

    // The test mod is compiled separately. Exercise the production snapshot and packet codec together.
    @SuppressWarnings("unchecked")
    private static String observe(GameTestHelper h,ServerLevel level,BlockPos at,double y,int mask) {
        var hit=new BlockHitResult(Vec3.atCenterOf(at).add(0,y,.5),Direction.SOUTH,at,false);
        var buf=new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        try {
            var type=Class.forName("principia.Observation");
            var sample=type.getDeclaredMethod("sample",ServerLevel.class,BlockHitResult.class,int.class);
            sample.setAccessible(true);
            var packet=sample.invoke(null,level,hit,mask);
            if(packet==null) return "";
            var field=type.getDeclaredField("CODEC"); field.setAccessible(true);
            var codec=(net.minecraft.network.codec.StreamCodec<net.minecraft.network.FriendlyByteBuf,Object>)field.get(null);
            codec.encode(buf,packet);
            h.assertTrue(packet.equals(codec.decode(buf)) && !buf.isReadable(),"Observation codec mismatch");
            return packet.toString();
        } catch(ReflectiveOperationException ex) { throw new IllegalStateException(ex); }
        finally { buf.release(); }
    }
    // The client animation samples individual rotors at different ticks during acceleration.
    // Compare both shaft velocities on the same solver step instead.
    private static double shaftSpeed(ServerLevel level,BlockPos at) {
        try {
            var data=Class.forName("principia.mechanics.FactoryData");
            var of=data.getDeclaredMethod("of",ServerLevel.class);
            var lookup=data.getDeclaredMethod("lookup",BlockPos.class);
            var pos=data.getDeclaredMethod("pos",BlockPos.class);
            of.setAccessible(true); lookup.setAccessible(true); pos.setAccessible(true);
            Object workshop=lookup.invoke(of.invoke(null,level),at);
            return (double)workshop.getClass().getMethod("speed",pos.getReturnType()).invoke(workshop,pos.invoke(null,at));
        } catch (ReflectiveOperationException ex) { throw new IllegalStateException(ex); }
    }
    private static void strap(net.minecraft.server.level.ServerPlayer p,BlockPos a,BlockPos b) {
        p.setShiftKeyDown(false);
        p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(item("transmission_belt")));
        for (BlockPos pos:new BlockPos[]{a,b}) {
            var hit=new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false);
            p.gameMode.useItemOn(p,p.serverLevel(),p.getMainHandItem(),InteractionHand.MAIN_HAND,hit);
        }
    }
    private static String benchStats(ServerLevel level,BlockPos pos) {
        try {
            var data=Class.forName("principia.mechanics.FactoryData");
            var of=data.getDeclaredMethod("of",ServerLevel.class);
            var lookup=data.getDeclaredMethod("lookup",BlockPos.class);
            var profiles=data.getDeclaredField("profiles");
            of.setAccessible(true); lookup.setAccessible(true); profiles.setAccessible(true);
            var factory=of.invoke(null,level);
            var profile=((java.util.Map<?,?>)profiles.get(factory)).get(lookup.invoke(factory,pos));
            var summary=profile.getClass().getDeclaredMethod("summary");
            summary.setAccessible(true);
            return (String)summary.invoke(profile);
        } catch (ReflectiveOperationException ex) { throw new IllegalStateException(ex); }
    }

    @GameTest(template="empty",templateNamespace="principia_test",timeoutTicks=160)
    public static void loadBench(GameTestHelper h) {
        var level=h.getLevel();
        var p=h.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.CREATIVE);
        var site=h.absolutePos(new BlockPos(7,4,7));
        var cp=new ChunkPos(site);
        var hub=new BlockPos(Math.clamp(site.getX(),cp.getMinBlockX()+1,cp.getMaxBlockX()-1),site.getY(),site.getZ());
        var brake=hub.east();
        p.setPos(hub.getX()+.5,hub.getY(),hub.getZ()-3.5);
        level.setBlockAndUpdate(hub.below(),Blocks.STONE.defaultBlockState());
        use(p,hub.below(),"cvt_plan",true);
        double[] omega=new double[4];
        for(int i=0;i<4;i++) {
            int phase=i;
            h.runAtTickTime(30*(i+1),()->{
                omega[phase]=shaftSpeed(level,brake);
                String text=observe(h,level,brake,0,129);
                String value=new String[]{"0.00","20.00","60.00","0.00"}[phase];
                h.assertTrue(text.contains("本轴折算 "+value+" kN·m"),"Wrong bench setting "+text);
                if (phase<3) use(p,brake,null,false);
                else {
                    use(p,brake,null,true);
                    String stats=benchStats(level,brake);
                    System.out.println("PRINCIPIA BENCH "+java.util.Arrays.toString(omega)+" "+stats);
                    h.assertTrue(omega[0]>omega[1] && omega[1]>0 && omega[2]==0 && omega[3]>omega[1]
                            && stats.contains("100 刻"),"Load cycle or profiler failed");
                    for(var at:java.util.List.of(hub.west(),hub,brake,hub.below())) level.removeBlock(at,false);
                    h.succeed();
                }
            });
        }
    }

    @GameTest(template="empty",templateNamespace="principia_test",timeoutTicks=100)
    public static void firstPlate(GameTestHelper h) {
        var level=h.getLevel();
        var p=h.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.CREATIVE);
        var plan=new ItemStack(item("mill_plan"));
        p.setItemInHand(InteractionHand.MAIN_HAND,plan);
        for(int i=0;i<2;i++) plan.use(level,p,InteractionHand.MAIN_HAND);
        var inv=p.getInventory();
        h.assertTrue(inv.countItem(net.minecraft.world.item.Items.WRITTEN_BOOK)==1,"Guide missing or duplicated");
        var manual=inv.items.stream().filter(s->s.is(net.minecraft.world.item.Items.WRITTEN_BOOK)).findFirst().orElseThrow();
        h.assertTrue(manual.get(net.minecraft.core.component.DataComponents.WRITTEN_BOOK_CONTENT).pages().size()==6,"Guide pages");
        var site=h.absolutePos(new BlockPos(7,3,7));
        var cp=new ChunkPos(site);
        var roll=new BlockPos(Math.clamp(site.getX(),cp.getMinBlockX()+3,cp.getMaxBlockX()-1),site.getY(),
                Math.clamp(site.getZ(),cp.getMinBlockZ()+2,cp.getMaxBlockZ()-2));
        p.setPos(roll.getX()+.5,roll.getY(),roll.getZ()-3.5);
        for(int x=-3;x<=1;x++) for(int z=-2;z<=2;z++) level.setBlockAndUpdate(roll.offset(x,-1,z),Blocks.STONE.defaultBlockState());
        use(p,roll.below(),"mill_plan",false);
        use(p,roll,null,false);
        var old=p.containerMenu;
        for(var at:java.util.List.of(roll,roll.above()))
            level.setBlockAndUpdate(at,net.minecraft.world.level.block.Block.byItem(item("toothed_roll")).defaultBlockState());
        h.assertTrue(!old.stillValid(p),"Old smooth roller panel survived replacement");
        p.closeContainer();
        h.runAtTickTime(8,()->{
            use(p,roll,null,false);
            h.assertTrue(p.containerMenu!=p.inventoryMenu && p.containerMenu.stillValid(p),"Toothed roll console");
            h.assertTrue(p.containerMenu.clickMenuButton(p,9),"Enable automatic feeding");
            p.closeContainer();
            h.assertTrue(observe(h,level,roll,0,1).contains("齿面轧辊"),"Roll identification");
            var input=level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK,roll,Direction.NORTH);
            h.assertTrue(input!=null && input.insertItem(0,new ItemStack(item("hot_billet")),false).isEmpty(),"Toothed intake");
        });
        h.runAtTickTime(65,()->{
            h.assertTrue(drops(level,roll.south(),"steel_plate_20mm")==1,"Toothed roll did not deliver one plate");
            h.succeed();
        });
    }

    @GameTest(template="empty",templateNamespace="principia_test",timeoutTicks=60)
    public static void opticalTelemetry(GameTestHelper h) {
        var level=h.getLevel();
        var source=h.absolutePos(new BlockPos(1,2,1));
        level.setBlockAndUpdate(source,net.minecraft.world.level.block.Block.byItem(item("optical_source")).defaultBlockState());
        h.runAtTickTime(8,()->{
            String light=observe(h,level,source,0,16);
            h.assertTrue(light.contains("光斑") && !light.contains("RPM"),"Optical source reading "+light);
            h.assertTrue(observe(h,level,source,0,31).contains("光斑"),"Combined goggles lost optical module");
            h.assertTrue(observe(h,level,source,0,128).isEmpty() && observe(h,level,source,0,15).isEmpty(),
                    "Optical data leaked to mechanical instruments");
            level.removeBlock(source,false);
            String pass = System.getProperty("principia.test.restart", "");
            if (pass.isEmpty()) h.succeed();
            else opticalRestart(h, level, pass);
        });
    }

    private static void opticalRestart(GameTestHelper h, ServerLevel level, String pass) {
        var emitter = new BlockPos(-32440, 128, -32440);
        var sensor = emitter.north(2);
        var chunk = new ChunkPos(emitter);
        level.setChunkForced(chunk.x, chunk.z, true);
        level.getChunkAt(emitter);
        boolean write = pass.equals("write");
        if (write) {
            h.assertTrue(level.isEmptyBlock(emitter) && level.isEmptyBlock(sensor), "Optical fixture occupied");
            level.setBlockAndUpdate(emitter, net.minecraft.world.level.block.Block.byItem(item("optical_source")).defaultBlockState());
            level.setBlockAndUpdate(sensor, net.minecraft.world.level.block.Block.byItem(item("optical_sensor")).defaultBlockState());
        }
        // Read earlier than we wrote: a freshly reconstructed optical clock must not pass.
        h.runAtTickTime(write ? 44 : 16, () -> {
            String packet = observe(h, level, sensor, 0, 16);
            var sample = java.util.regex.Pattern.compile("信号 100[.]00 W @ 第 ([0-9]+) 刻").matcher(packet);
            h.assertTrue(sample.find() && Long.parseLong(sample.group(1)) >= 32, "Optical sample not restored: " + packet);
            System.out.println("PRINCIPIA RESTART: " + sample.group() + " " + pass);
            level.setChunkForced(chunk.x, chunk.z, false);
            h.succeed();
        });
    }

    // Only the fixture requests chunks. The southern neighbour must remain absent until explicitly opened.
    @GameTest(template="empty",templateNamespace="principia_test",timeoutTicks=220)
    public static void chunkSafety(GameTestHelper h) {
        var level=h.getLevel();
        String pass=System.getProperty("principia.test.restart","");
        var inlet=new BlockPos(-32009,76,pass.isEmpty() ? -32001 : -32161);
        var output=inlet.south();
        var spare=inlet.north(5);
        var belt=net.minecraft.world.level.block.Block.byItem(item("belt")).defaultBlockState();
        var motor=net.minecraft.world.level.block.Block.byItem(item("motor")).defaultBlockState();
        var shaft=net.minecraft.world.level.block.Block.byItem(item("shaft")).defaultBlockState();
        var edge=inlet.east(8).north(8);
        var cp=new ChunkPos(inlet);
        // FULL (radius zero) keeps only the fixture chunk resident through the assertion.
        // Repeated synchronous getChunkAt calls alone can race unloading after a restart.
        var ticket=net.minecraft.server.level.TicketType.FORCED;
        level.getChunkSource().addRegionTicket(ticket,cp,0,cp);
        level.getChunkAt(inlet);
        if (!pass.equals("read")) {
            level.setBlock(inlet,belt,18);
            level.setBlock(inlet.west(),motor,18);
            level.setBlock(spare,shaft,18);
            level.setBlock(spare.west(),motor,18);
        }
        h.runAtTickTime(6,()->{
            if (pass.equals("read")) return;
            var input=level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK,inlet,Direction.UP);
            h.assertTrue(input!=null && input.insertItem(0,new ItemStack(item("hot_billet")),false).isEmpty(),"No seam intake");
        });
        h.runAtTickTime(50,()->{
            h.assertTrue(level.getChunkSource().getChunkNow(cp.x,cp.z+1)==null,"Boundary forced an absent neighbour");
            h.assertTrue(level.hasChunkAt(inlet) && level.getBlockState(inlet).is(belt.getBlock()),"Fixture source unavailable "+pass);
            String view=observe(h,level,inlet,0,8);
            h.assertTrue(view.contains("邻区块未加载") && shaftSpeed(level,inlet)==0 && shaftSpeed(level,spare)>0,
                    "Wrong boundary brake: "+view);
            h.assertTrue(level.getBlockEntity(inlet).getUpdateTag(level.registryAccess()).getInt("indicator")!=0,"Lost held stock");
            System.out.println("PRINCIPIA CHUNK: absent south, held input, spare turning "+pass);
            level.getChunkSource().removeRegionTicket(ticket,cp,0,cp);
            if (pass.equals("write")) { h.succeed(); return; }
            level.setChunkForced(cp.x,cp.z,true);
            level.getChunkAt(output);
            level.setBlockAndUpdate(output.below(),Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(edge.west(),motor);
            level.setBlockAndUpdate(edge,shaft);
            level.setBlockAndUpdate(edge.east(),shaft);
            level.setBlockAndUpdate(edge.east(2),motor);
        });
        if (pass.equals("write")) return;
        h.runAtTickTime(85,()->{
            for (var p:java.util.List.of(edge,edge.east())) {
                h.assertTrue(shaftSpeed(level,p)==0 && observe(h,level,p,0,8).contains("跨区块连接暂停"),
                        "Unprotected split shaft "+p);
            }
            level.removeBlock(edge.east(),false);
        });
        h.runAtTickTime(150,()->{
            h.assertTrue(shaftSpeed(level,edge)>0 && !observe(h,level,edge,0,8).contains("跨区块连接暂停"),"Brake latched");
            h.assertTrue(drops(level,output,"hot_billet")==1 && shaftSpeed(level,inlet)>0,"Lost or duplicated seam handoff");
            for (var e:level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new net.minecraft.world.phys.AABB(output).inflate(3),e->e.isAlive() && e.getItem().is(item("hot_billet")))) e.discard();
            for (var p:java.util.List.of(inlet,inlet.west(),spare,spare.west(),edge,edge.west(),edge.east(2),output.below()))
                level.removeBlock(p,false);
            level.setChunkForced(cp.x,cp.z,false);
            System.out.println("PRINCIPIA CHUNK: one exit and split shaft recovery "+pass);
            h.succeed();
        });
    }

    @GameTest(template="empty",templateNamespace="principia_test",timeoutTicks=1080)
    public static void tandem(GameTestHelper h) {
        var level=h.getLevel();
        var p=h.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.CREATIVE);
        var site=h.absolutePos(new BlockPos(7,3,7));
        var cp=new ChunkPos(site);
        var root=new BlockPos(Math.clamp(site.getX(),cp.getMinBlockX()+2,cp.getMaxBlockX()-3),
                site.getY()+1,Math.clamp(site.getZ(),cp.getMinBlockZ()+1,cp.getMaxBlockZ()-5));
        var first=root.east(2);
        var last=first.south(4);
        p.setPos(root.getX()+.5,root.getY(),root.getZ()-3.5);
        level.setBlockAndUpdate(root.below(2),Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(last,Blocks.STONE.defaultBlockState());
        use(p,root.below(2),"tandem_plan",false);
        h.assertTrue(level.isEmptyBlock(root),"Obstructed plan left partial mill");
        level.removeBlock(last,false);
        use(p,root.below(2),"tandem_plan",false);
        p.getInventory().clearContent();
        var cap=net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK;
        h.runAtTickTime(15,()->{
            for (int i=0;i<3;i++) {
                var mill=root.south(2*i);
                h.assertTrue(speed(level,mill)>0 && speed(level,mill.above())== -speed(level,mill),"Stand rotation "+i);
                h.assertTrue(observe(h,level,mill,0,8).contains((20-5*i)+".0 mm"),"Stand gap "+i);
            }
            h.assertTrue(level.getCapability(cap,first,Direction.NORTH)==null,"Pulley accepted material");
            h.assertTrue(observe(h,level,first.south(),0,15).contains("Ø500 mm"),"Missing pulley telemetry");
            strap(p,last,last.north());
        });
        h.runAtTickTime(30,()->{
            h.assertTrue(speed(level,first)>0 && speed(level,last)==0,"Adjacent bare rims transmitted power");
            strap(p,first,last);
        });
        h.runAtTickTime(48,()->{
            h.assertTrue(speed(level,last)>0,"Takeoff did not reconnect");
            var stock=new net.minecraft.world.entity.item.ItemEntity(level,root.getX()+.5,root.getY()+.1,root.getZ()-.5,
                    new ItemStack(item("hot_billet"),6));
            stock.setDeltaMovement(0,0,0);
            level.addFreshEntity(stock);
        });
        h.runAtTickTime(840,()->{
            h.assertTrue(drops(level,root.south(5),"steel_plate_10mm")==6 && drops(level,root,"hot_billet")==0,
                    "Expected six whole 2500 mm plates, received "+drops(level,root.south(5),"steel_plate_10mm"));
            for (int i=1;i<=4;i++) level.removeBlock(first.south(i),false);
            level.setBlockAndUpdate(last,net.minecraft.world.level.block.Block.byItem(item("small_pulley")).defaultBlockState());
            level.setBlockAndUpdate(first.south(2),Blocks.STONE.defaultBlockState());
            strap(p,first,last);
            h.assertTrue(level.isEmptyBlock(first.south()) && level.isEmptyBlock(last.north()),"Obstructed belt partially built");
            level.removeBlock(first.south(2),false);
            strap(p,first,last);
        });
        h.runAtTickTime(874,()->{
            h.assertTrue(shaftSpeed(level,first)>0 && Math.abs(shaftSpeed(level,last)-2*shaftSpeed(level,first))<1e-9,"Wrong open belt ratio");
            h.assertTrue(level.getCapability(cap,first.south(),Direction.NORTH)==null &&
                    observe(h,level,first.south(),0,15).contains("带速"),"Unexpected span capability");
            level.removeBlock(first.south(2),false);
            h.assertTrue(level.isEmptyBlock(first.south()) && level.isEmptyBlock(last.north()),"Floating belt after break");
        });
        h.runAtTickTime(880,()->{
            h.assertTrue(speed(level,last)==0 && speed(level,first)>0,"Broken span still transmits");
            strap(p,last,first);
            level.removeBlock(last,false);
            h.assertTrue(level.isEmptyBlock(first.south()) && level.isEmptyBlock(last.north()),"Dangling after wheel removal");
            String pass=System.getProperty("principia.test.restart", "");
            if (!pass.isEmpty()) {
                var store=new BlockPos(Integer.getInteger("principia.test.x",8),34,Integer.getInteger("principia.test.z",8));
                level.getChunkAt(store);
                if (pass.equals("write")) {
                    for (int i=0;i<=3;i++) h.assertTrue(level.isEmptyBlock(store.south(i)),"Occupied belt fixture");
                    h.assertTrue(level.isEmptyBlock(store.west()),"Occupied motor fixture");
                    level.setBlockAndUpdate(store.west(),net.minecraft.world.level.block.Block.byItem(item("motor")).defaultBlockState());
                    level.setBlockAndUpdate(store,net.minecraft.world.level.block.Block.byItem(item("large_pulley")).defaultBlockState());
                    level.setBlockAndUpdate(store.south(3),net.minecraft.world.level.block.Block.byItem(item("small_pulley")).defaultBlockState());
                    strap(p,store,store.south(3));
                }
            }
        });
        h.runAtTickTime(905,()->{
            String pass=System.getProperty("principia.test.restart", "");
            if (!pass.isEmpty()) {
                var store=new BlockPos(Integer.getInteger("principia.test.x",8),34,Integer.getInteger("principia.test.z",8));
                level.getChunkAt(store);
                h.assertTrue(shaftSpeed(level,store)>0 && Math.abs(shaftSpeed(level,store.south(3))-3*shaftSpeed(level,store))<1e-9,"Belt restart "+pass);
                if (pass.equals("read")) {
                    level.removeBlock(store,false); level.removeBlock(store.west(),false); level.removeBlock(store.south(3),false);
                }
                System.out.println("PRINCIPIA RESTART: belt ratio 3:1 "+pass);
            }
            System.out.println("PRINCIPIA TANDEM: six whole plates, strap toggle, ratio and disconnection passed");
            h.succeed();
        });
    }

    @GameTest(template="empty",templateNamespace="principia_test",timeoutTicks=530)
    public static void cutter(GameTestHelper h) {
        var level=h.getLevel();
        var p=h.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.CREATIVE);
        BlockPos site=h.absolutePos(new BlockPos(7,3,7));
        var chunk=new ChunkPos(site);
        BlockPos at=new BlockPos(Math.clamp(site.getX(),chunk.getMinBlockX()+3,chunk.getMaxBlockX()-1),
                site.getY(),Math.clamp(site.getZ(),chunk.getMinBlockZ()+2,chunk.getMaxBlockZ()-2));
        p.setPos(at.getX()+.5,at.getY(),at.getZ()-3.5);
        for(int x=-3;x<=1;x++) for(int z=-2;z<=2;z++)
            level.setBlockAndUpdate(at.offset(x,-1,z),Blocks.STONE.defaultBlockState());
        use(p,at.below(),"rotary_shear_plan",false);
        p.getInventory().clearContent();
        var plate=new ItemStack(item("steel_plate_20mm"));
        int feed=(200<<18)|250000;
        var loose=new net.minecraft.world.entity.item.ItemEntity(level,at.getX()+.5,at.getY()+.1,at.getZ()-.5,plate.copyWithCount(2));
        var hit=new BlockHitResult(Vec3.atCenterOf(at.above()),Direction.NORTH,at.above(),false);
        h.runAtTickTime(10,()->{
            p.setItemInHand(InteractionHand.MAIN_HAND,plate.copyWithCount(2));
            p.gameMode.useItemOn(p,level,p.getMainHandItem(),InteractionHand.MAIN_HAND,hit);
            h.assertTrue(p.getMainHandItem().getCount()==1,"Blade hand feed did not consume exactly one");
            p.getInventory().setItem(10,p.getMainHandItem());
            p.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
            p.gameMode.useItemOn(p,level,p.getMainHandItem(),InteractionHand.MAIN_HAND,hit);
            var menu=p.containerMenu;
            h.assertTrue(menu!=p.inventoryMenu && menu.stillValid(p) && menu.clickMenuButton(p,2),"No knife menu or recovery");
            h.assertTrue(!menu.clickMenuButton(p,2) && p.getInventory().countItem(plate.getItem())==2,"Double take");
            h.assertTrue(!menu.clickMenuButton(p,feed-1) && menu.clickMenuButton(p,feed)
                    && !menu.clickMenuButton(p,feed) && p.getInventory().countItem(plate.getItem())==1,"Console handoff");
            h.assertTrue(menu.clickMenuButton(p,5),"Brake command");
        });
        h.runAtTickTime(25,()->{
            var menu=p.containerMenu;
            h.assertTrue(speed(level,at)==0 && speed(level,at.above())==0 && observe(h,level,at,0,8).contains("制动"),"Both shafts must brake");
            h.assertTrue(menu.clickMenuButton(p,2) && !menu.clickMenuButton(p,feed) && menu.clickMenuButton(p,4),"Stopped feed or recovery");
            loose.setNoPickUpDelay(); loose.setDeltaMovement(Vec3.ZERO); level.addFreshEntity(loose);
        });
        h.runAtTickTime(40,()->{
            var port=level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK,at.above(),Direction.UP);
            h.assertTrue(port!=null && !port.insertItem(0,plate,true).isEmpty() && loose.getItem().getCount()==2,"Manual recovery refilled");
            h.assertTrue(p.containerMenu.clickMenuButton(p,7) && port.insertItem(0,plate,true).isEmpty(),"Top simulation");
        });
        h.runAtTickTime(50,()->{
            var menu=p.containerMenu;
            h.assertTrue(loose.isAlive() && loose.getItem().getCount()==1 && menu.clickMenuButton(p,2),"Loose intake count");
            loose.discard();
            level.setBlockAndUpdate(at.above(2),Blocks.HOPPER.defaultBlockState());
            var hopper=(net.minecraft.world.level.block.entity.HopperBlockEntity)level.getBlockEntity(at.above(2));
            hopper.setItem(0,plate.copyWithCount(2));
            h.assertTrue(menu.clickMenuButton(p,7),"Re-enable intake");
        });
        h.runAtTickTime(65,()->{
            var hopper=(net.minecraft.world.level.block.entity.HopperBlockEntity)level.getBlockEntity(at.above(2));
            h.assertTrue(hopper.getItem(0).getCount()==1 && p.containerMenu.clickMenuButton(p,2),"Top hopper over/under feed");
            hopper.clearContent(); level.removeBlock(at.above(2),false);
            // Move the west bearing support below it to leave room for a belt motor.
            level.setBlockAndUpdate(at.west().below(),net.minecraft.world.level.block.Block.byItem(item("frame")).defaultBlockState());
            level.setBlockAndUpdate(at.north().west(),net.minecraft.world.level.block.Block.byItem(item("motor")).defaultBlockState());
            level.setBlockAndUpdate(at.north(),net.minecraft.world.level.block.Block.byItem(item("belt")).defaultBlockState());
            var belt=level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK,at.north(),Direction.UP);
            h.assertTrue(belt!=null && belt.insertItem(0,plate,false).isEmpty(),"Belt feed");
        });
        h.runAtTickTime(132,()->{
            h.assertTrue(observe(h,level,at.north(),0,8).contains("出口受阻") && speed(level,at)!=0,"Manual cutter drained belt or lost support");
            h.assertTrue(p.containerMenu.clickMenuButton(p,7),"Enable line");
        });
        h.runAtTickTime(465,()->{
            h.assertTrue(drops(level,at,"cut_steel_plate_20mm")==2 && drops(level,at,"workpiece")==1,"Belt to shear failed");
            var old=p.containerMenu;
            level.removeBlock(at,false);
            h.assertTrue(!old.stillValid(p) && !old.clickMenuButton(p,5),"Detached menu");
            String pass=System.getProperty("principia.test.restart", "");
            if (pass.equals("write") || pass.equals("read")) {
                // Same saved controls for the single-block and rotary shears. Use the compact one here.
                BlockPos store=new BlockPos(Integer.getInteger("principia.test.x",8),22,Integer.getInteger("principia.test.z",8));
                level.getChunkAt(store);
                boolean writing=pass.equals("write");
                if (writing) {
                    h.assertTrue(level.isEmptyBlock(store) && level.isEmptyBlock(store.west()),"Cutter restart fixture occupied");
                    level.setBlockAndUpdate(store,net.minecraft.world.level.block.Block.byItem(item("mechanical_shear")).defaultBlockState());
                    level.setBlockAndUpdate(store.west(),net.minecraft.world.level.block.Block.byItem(item("motor")).defaultBlockState());
                }
                p.closeContainer();
                p.setPos(store.getX()+.5,store.getY(),store.getZ()-2.5);
                p.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
                var target=new BlockHitResult(Vec3.atCenterOf(store),Direction.NORTH,store,false);
                p.gameMode.useItemOn(p,level,p.getMainHandItem(),InteractionHand.MAIN_HAND,target);
                var panel=p.containerMenu;
                h.assertTrue(panel!=p.inventoryMenu && panel.stillValid(p),"Missing saved cutter");
                if (writing) {
                    h.assertTrue(panel.clickMenuButton(p,6) && panel.clickMenuButton(p,5),"Set cutter controls");
                } else {
                    h.assertTrue(observe(h,level,store,0,8).contains("制动") && panel.clickMenuButton(p,4),"Brake lost on restart");
                    var input=level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK,store,Direction.UP);
                    h.assertTrue(input!=null && !input.insertItem(0,plate,true).isEmpty() && panel.clickMenuButton(p,7)
                            && input.insertItem(0,plate,true).isEmpty(),"Manual intake lost on restart");
                    level.removeBlock(store,false); level.removeBlock(store.west(),false);
                }
                System.out.println("PRINCIPIA RESTART: cutter manual intake and brake "+pass);
            }
            System.out.println("PRINCIPIA CUTTER: hand, console, brake, loose items, hopper and belt passed");
            h.succeed();
        });
    }

    @GameTest(template="empty",templateNamespace="principia_test",timeoutTicks=1150)
    public static void rotary(GameTestHelper h) {
        ServerLevel level=h.getLevel();
        var p=h.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.CREATIVE);
        BlockPos site=h.absolutePos(new BlockPos(7,3,7));
        var chunk=new ChunkPos(site);
        BlockPos at=new BlockPos(Math.clamp(site.getX(),chunk.getMinBlockX()+4,chunk.getMaxBlockX()-1),
                site.getY(),Math.clamp(site.getZ(),chunk.getMinBlockZ()+1,chunk.getMaxBlockZ()-2));
        p.setPos(at.getX()+.5,at.getY(),at.getZ()-3.5);
        for(int x=-3;x<=1;x++) for(int z=-1;z<=2;z++)
            level.setBlockAndUpdate(at.offset(x,-1,z),Blocks.STONE.defaultBlockState());
        use(p,at.below(),"rotary_shear_plan",false);
        h.assertTrue(level.getBlockState(at).is(net.minecraft.world.level.block.Block.byItem(item("shear_feed"))),"No rotary shear");
        h.runAtTickTime(10,()->{
            h.assertTrue(observe(h,level,at,0,8).contains("500.0 mm"),"Wrong initial pitch");
            use(p,at,"steel_plate_20mm",false);
            h.assertTrue(p.getMainHandItem().isEmpty(),"Hand feed failed");
        });
        h.runAtTickTime(300,()->{
            h.assertTrue(drops(level,at,"cut_steel_plate_20mm")==2 && drops(level,at,"workpiece")==1,"Wrong 500 mm cuts");
            level.setBlockAndUpdate(at.west(2),net.minecraft.world.level.block.Block.byItem(item("fine_gear_60")).defaultBlockState());
        });
        h.runAtTickTime(310,()->{
            h.assertTrue(speed(level,at)==0 && speed(level,at.above())==0,"Incompatible gears engaged");
            level.setBlockAndUpdate(at.west(2).above(),net.minecraft.world.level.block.Block.byItem(item("fine_gear_30")).defaultBlockState());
        });
        h.runAtTickTime(325,()->{
            h.assertTrue(observe(h,level,at,0,8).contains("250.0 mm"),"No knife acceleration");
            var input=level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK,at,Direction.NORTH);
            var plate=new ItemStack(item("steel_plate_20mm"));
            h.assertTrue(input!=null && !input.insertItem(0,new ItemStack(item("hot_billet")),true).isEmpty()
                    && input.insertItem(0,plate.copy(),true).isEmpty() && input.insertItem(0,plate,false).isEmpty(),"Rotary hopper intake");
            level.setBlockAndUpdate(at.south(),Blocks.STONE.defaultBlockState());
        });
        h.runAtTickTime(460,()->{
            h.assertTrue(drops(level,at,"workpiece")==1 && observe(h,level,at,0,8).contains("出口受阻"),"Blocked blade released");
            level.removeBlock(at.south(),false);
        });
        h.runAtTickTime(745,()->{
            h.assertTrue(drops(level,at,"workpiece")==6 && drops(level,at,"cut_steel_plate_20mm")==2,"Missing 250 mm pieces");
            for(var entity:level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new net.minecraft.world.phys.AABB(at).inflate(3),e -> e.isAlive() && e.getItem().is(item("workpiece")))) {
                var tag=entity.getItem().get(net.minecraft.core.component.DataComponents.CUSTOM_DATA).copyTag().getCompound("principia:workpiece");
                h.assertTrue(tag.getInt("gauge")==200 && tag.getInt("units")==50000,"Wrong volume");
            }
            // The blueprint may have supplied spare stock. Measure the inventory delta.
            use(p,at,"steel_plate_20mm",false);
            h.assertTrue(p.getMainHandItem().isEmpty(),"Recovery input was rejected");
            int before=p.getInventory().countItem(item("steel_plate_20mm"));
            use(p,at,null,true);
            h.assertTrue(p.getInventory().countItem(item("steel_plate_20mm"))==before+1,"Manual recovery");
            use(p,at,"steel_plate_20mm",false);
            level.removeBlock(at.above(),false);
        });
        h.runAtTickTime(760,()->{
            h.assertTrue(speed(level,at)==0 && drops(level,at,"steel_plate_20mm")==1,"Missing brake or wrong refund");
            // Move the gear pair one block west. Only the upper branch gets a CVT.
            for (var e:level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new net.minecraft.world.phys.AABB(at).inflate(4))) e.discard();
            String[] row={"motor","gear_40","shaft"};
            for (int i=0;i<3;i++) level.setBlockAndUpdate(at.west(4-i),
                    net.minecraft.world.level.block.Block.byItem(item(row[i])).defaultBlockState());
            level.setBlockAndUpdate(at.above(),net.minecraft.world.level.block.Block.byItem(item("knife_rotor")).defaultBlockState());
            level.setBlockAndUpdate(at.above().west(3),net.minecraft.world.level.block.Block.byItem(item("gear_40")).defaultBlockState());
            level.setBlockAndUpdate(at.above().west(2),net.minecraft.world.level.block.Block.byItem(item("cvt")).defaultBlockState());
            use(p,at.above().west(2),null,false);
            adjust(p,p.containerMenu.containerId,0,4.0/3);
        });
        h.runAtTickTime(785,()->{
            h.assertTrue(observe(h,level,at,0,8).contains("375.0 mm"),"Wrong pitch on CVT knife branch");
            use(p,at,"steel_plate_20mm",false);
            h.assertTrue(p.getMainHandItem().isEmpty(),"CVT shear rejected plate");
        });
        h.runAtTickTime(1080,()->{
            int cuts=0,tails=0;
            for (var e:level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new net.minecraft.world.phys.AABB(at).inflate(3),e -> e.isAlive() && e.getItem().is(item("workpiece")))) {
                var tag=e.getItem().get(net.minecraft.core.component.DataComponents.CUSTOM_DATA).copyTag().getCompound("principia:workpiece");
                h.assertTrue(tag.getInt("gauge")==200,"Changed gauge");
                h.assertTrue(e.getItem().getHoverName().getString().contains("余料")==(tag.getInt("units")==25000),"Wrong rotary origin");
                if (tag.getInt("units")==75000) cuts+=e.getItem().getCount();
                if (tag.getInt("units")==25000) tails+=e.getItem().getCount();
            }
            h.assertTrue(cuts==3 && tails==1 && drops(level,at,"workpiece")==4,"Expected 3 x 375 mm plus 125 mm tail: "+cuts+"/"+tails);
            System.out.println("PRINCIPIA ROTARY: 500 -> 250 -> CVT 375 mm, obstruction, volume and refund passed");
            h.succeed();
        });
    }

    @GameTest(template="empty",templateNamespace="principia_test",timeoutTicks=380)
    public static void shear(GameTestHelper h) {
        var level=h.getLevel();
        var p=h.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.CREATIVE);
        var site=h.absolutePos(new BlockPos(7,3,7));
        var chunk=new ChunkPos(site);
        var at=new BlockPos(Math.max(site.getX(),chunk.getMinBlockX()+1),site.getY(),Math.min(site.getZ(),chunk.getMaxBlockZ()-2));
        p.setPos(at.getX()+.5,at.getY(),at.getZ()-3.5);
        for(int x=-1;x<=1;x++) for(int z=-1;z<=2;z++)
            level.setBlockAndUpdate(at.offset(x,-2,z),Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(at.below(),Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(at,net.minecraft.world.level.block.Block.byItem(item("mechanical_shear")).defaultBlockState());
        level.setBlockAndUpdate(at.west(),net.minecraft.world.level.block.Block.byItem(item("motor")).defaultBlockState());
        h.runAtTickTime(10,()->{
            var input=level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK,at,Direction.UP);
            h.assertTrue(input!=null,"Missing shear intake");
            h.assertTrue(!input.insertItem(0,new ItemStack(item("hot_billet")),true).isEmpty(),"Accepted 25 mm stock");
            var plate=new ItemStack(item("steel_plate_20mm"));
            h.assertTrue(input.insertItem(0,plate.copy(),true).isEmpty() && input.insertItem(0,plate,false).isEmpty(),"Plate intake");
            use(p,at,"wrench",true);
        });
        h.runAtTickTime(125,()->{
            h.assertTrue(drops(level,at,"cut_steel_plate_20mm")==1 && drops(level,at,"workpiece")==0,"Blocked scrap outlet");
            level.removeBlock(at.below(),false);
        });
        h.runAtTickTime(165,()->{
            h.assertTrue(drops(level,at,"cut_steel_plate_20mm")==2 && drops(level,at,"workpiece")==1,"Shear delivery");
            for (var e:level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new net.minecraft.world.phys.AABB(at).inflate(3),e->e.getItem().is(item("cut_steel_plate_20mm"))
                            || e.getItem().is(item("workpiece")))) e.discard();
            level.setBlockAndUpdate(at.below(),Blocks.STONE.defaultBlockState());
            use(p,at,"steel_plate_20mm",false);
            h.assertTrue(p.getMainHandItem().isEmpty(),"Second shear feed rejected");
        });
        var second=h.makeMockServerPlayerInLevel();
        second.setGameMode(GameType.CREATIVE);
        second.setPos(at.getX()+3.5,at.getY(),at.getZ()+.5);
        h.runAtTickTime(290,()->{
            h.assertTrue(drops(level,at,"cut_steel_plate_20mm")==1,"Expected only first cut before dismantle");
            use(p,at,null,false);
            use(second,at,null,false);
            var panel=p.containerMenu;
            var other=second.containerMenu;
            h.assertTrue(panel!=p.inventoryMenu && other!=second.inventoryMenu,"Missing shear panels");
            for (int i=0;i<36;i++) p.getInventory().setItem(i,new ItemStack(Blocks.STONE,64));
            h.assertTrue(!panel.clickMenuButton(p,2),"Full inventory accepted shear refund");
            h.assertTrue(level.removeBlock(at,false),"Failed to dismantle shear");
            h.assertTrue(!other.clickMenuButton(second,2) && !panel.stillValid(p),"Old shear panel active");
        });
        h.runAtTickTime(305,()->{
            var refunds=level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new net.minecraft.world.phys.AABB(at).inflate(3),e->e.isAlive() && e.getItem().is(item("long_steel_plate")));
            h.assertTrue(refunds.size()==1 && refunds.getFirst().getItem().getCount()==1
                    && drops(level,at,"cut_steel_plate_20mm")==1 && drops(level,at,"workpiece")==0
                    && second.getInventory().countItem(item("long_steel_plate"))==0,"Duplicate or missing shear recovery");
            var tag=refunds.getFirst().getItem().get(net.minecraft.core.component.DataComponents.CUSTOM_DATA)
                    .copyTag().getCompound("principia:workpiece");
            h.assertTrue(tag.getInt("gauge")==200 && tag.getInt("units")==150000 && tag.getBoolean("remnant"),
                    "Expected one intact 750 mm remnant");
            System.out.println("PRINCIPIA SHEAR: unblock 500+500+250 and shared dismantle 500+750 passed");
            h.succeed();
        });
    }

    @GameTest(template="empty",templateNamespace="principia_test",timeoutTicks=1950)
    public static void mill(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        var p = h.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.CREATIVE);
        BlockPos site = h.absolutePos(new BlockPos(7,2,7));
        var cp = new ChunkPos(site);
        BlockPos roll = new BlockPos(Math.clamp(site.getX(),cp.getMinBlockX()+3,cp.getMaxBlockX()-1),
                site.getY(),Math.clamp(site.getZ(),cp.getMinBlockZ()+2,cp.getMaxBlockZ()-2));
        BlockPos exit=roll.south(), motor=roll.west(3), support=roll.east().north(), gear=roll.above().west(2);
        p.setPos(roll.getX()+.5,roll.getY(),roll.getZ()-3.5);
        for(int x=-3;x<=1;x++) for(int z=-2;z<=2;z++) level.setBlockAndUpdate(roll.offset(x,-1,z),Blocks.STONE.defaultBlockState());
        use(p,roll.below(),"mill_plan",false);
        h.assertTrue(level.getBlockState(roll).is(net.minecraft.world.level.block.Block.byItem(item("roll"))),"Plan did not place roll");
        var frame=level.getBlockState(support); var power=level.getBlockState(motor); var teeth=level.getBlockState(gear);
        use(p,roll,null,false);
        var menu=p.containerMenu;
        h.assertTrue(menu!=p.inventoryMenu && menu.stillValid(p),"No mill screen");
        h.assertTrue(!menu.clickMenuButton(p,99),"Unexpected action");
        int before=p.getInventory().countItem(item("hot_billet"));
        h.assertTrue(menu.clickMenuButton(p,3) && p.getInventory().countItem(item("hot_billet"))==before-1,"Menu feed did not consume one");
        h.assertTrue(!menu.clickMenuButton(p,0),"Changed gap under load");
        h.runAtTickTime(4,()->{
            int n=p.getInventory().countItem(item("hot_billet"));
            menu.clickMenuButton(p,2); menu.clickMenuButton(p,2);
            h.assertTrue(p.getInventory().countItem(item("hot_billet"))==n+1,"Cancel lost or duplicated");
            menu.clickMenuButton(p,3);
        });
        h.runAtTickTime(46,()->{
            h.assertTrue(drops(level,exit,"steel_plate_20mm")==1,"Expected a 20 mm entity at outlet");
            h.assertTrue(menu.clickMenuButton(p,0),"10 mm not accepted");
            p.closeContainer();
            use(p,motor,"wrench",true);
            use(p,roll,"hot_billet",false);
        });
        h.runAtTickTime(87,()->{
            h.assertTrue(drops(level,exit,"steel_plate_10mm")==0 && speed(level,roll)==0,"Expected low torque stall");
            String overload=observe(h,level,roll,0,15);
            h.assertTrue(overload.contains("堵转") && overload.contains("过载"),"No stall diagnosis");
            use(p,motor,"wrench",true);
            level.setBlockAndUpdate(exit,Blocks.STONE.defaultBlockState());
        });
        h.runAtTickTime(144,()->{
            h.assertTrue(drops(level,exit,"steel_plate_10mm")==0,"Ejected into obstacle");
            h.assertTrue(level.getBlockEntity(roll).getUpdateTag(level.registryAccess()).getInt("indicator")==10,"Missing blocked plate");
            h.assertTrue(observe(h,level,roll,0,8).contains("出口被挡"),"No blocked outlet diagnosis");
            level.removeBlock(exit,false);
        });
        h.runAtTickTime(150,()->{
            h.assertTrue(drops(level,exit,"steel_plate_10mm")==1,"No automatic release after clearing outlet");
            h.assertTrue(Math.abs(speed(level,roll))>0,"Idle mill not rotating");
            level.removeBlock(support,false);
        });
        h.runAtTickTime(152,()->{
            h.assertTrue(speed(level,roll)==0 && speed(level,roll.above())==0,"Broken support did not brake");
            h.assertTrue(observe(h,level,roll,0,8).contains("查轴承与机架"),"Missing support not located");
            level.setBlockAndUpdate(support,frame);
        });
        h.runAtTickTime(161,()->{
            h.assertTrue(Math.abs(speed(level,roll))>0,"Did not restart after repair");
            level.removeBlock(gear,false);
        });
        h.runAtTickTime(163,()->{
            h.assertTrue(speed(level,roll)==0 && speed(level,roll.above())==0,"Broken gear did not brake");
            level.setBlockAndUpdate(gear,teeth);
        });
        h.runAtTickTime(176,()->{
            use(p,roll,"hot_billet",false);
            level.removeBlock(motor,false);
        });
        h.runAtTickTime(179,()->{
            h.assertTrue(speed(level,roll)==0 && speed(level,roll.above())==0,"No motor but still rotating");
            use(p,roll,null,false);
            int n=p.getInventory().countItem(item("hot_billet"));
            p.containerMenu.clickMenuButton(p,2);
            h.assertTrue(p.getInventory().countItem(item("hot_billet"))==n+1,"Could not take after power loss");
            p.closeContainer();
            level.setBlockAndUpdate(motor,power);
        });
        h.runAtTickTime(190,()->{
            use(p,roll,"hot_billet",false);
            use(p,roll,null,false);
            level.removeBlock(roll.above(),false);
            h.assertTrue(!p.containerMenu.clickMenuButton(p,2),"Stale menu accepted");
        });
        h.runAtTickTime(196,()->{
            h.assertTrue(speed(level,roll)==0,"Single roll still moving");
            // Collect the verified refund before the upper roll is put back into its cell.
            // Otherwise the displaced billet can land outside later cleanup but inside the belt census.
            var refund=level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new net.minecraft.world.phys.AABB(roll).inflate(3),e->e.isAlive() && e.getItem().is(item("hot_billet")));
            h.assertTrue(refund.size()==1 && refund.getFirst().getItem().getCount()==1,"Dismantle refund missing or duplicated");
            refund.getFirst().discard();
            h.assertTrue(drops(level,exit,"steel_plate_20mm")==1 && drops(level,exit,"steel_plate_10mm")==1,"Duplicate plate");
            level.setBlockAndUpdate(roll.above(),level.getBlockState(roll));
            level.setBlockAndUpdate(exit,Blocks.STONE.defaultBlockState());
            use(p,roll,"hot_billet",false);
        });
        h.runAtTickTime(244,()->{
            h.assertTrue(level.getBlockEntity(roll).getUpdateTag(level.registryAccess()).getInt("indicator")==20,"No blocked plate to recover");
            use(p,roll,null,false);
            int n=p.getInventory().countItem(item("steel_plate_20mm"));
            p.containerMenu.clickMenuButton(p,2);
            p.containerMenu.clickMenuButton(p,2);
            h.assertTrue(p.getInventory().countItem(item("steel_plate_20mm"))==n+1,"Manual outlet claim lost or duplicated");
            p.closeContainer();
            use(p,roll,"hot_billet",false);
        });
        h.runAtTickTime(291,()->{
            h.assertTrue(level.getBlockEntity(roll).getUpdateTag(level.registryAccess()).getInt("indicator")==20,"Blocked plate disappeared");
            level.removeBlock(roll,false);
            level.removeBlock(roll.above(),false);
        });
        h.runAtTickTime(296,()->{
            h.assertTrue(drops(level,exit,"steel_plate_20mm")==2,"Dismantling trapped or duplicated blocked plate");
            level.removeBlock(exit,false);
            level.setBlockAndUpdate(roll,net.minecraft.world.level.block.Block.byItem(item("roll")).defaultBlockState());
            level.setBlockAndUpdate(roll.above(),level.getBlockState(roll));
            for (var e:level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,new net.minecraft.world.phys.AABB(roll).inflate(4))) e.discard();
            use(p,roll,null,false);
            var panel=p.containerMenu;
            h.assertTrue(!panel.clickMenuButton(p,1000) && !panel.clickMenuButton(p,1201),"Invalid gap accepted");
            h.assertTrue(panel.clickMenuButton(p,1166) && panel.clickMenuButton(p,22),"Set / step to 16.5 mm");
            h.assertTrue(!panel.clickMenuButton(p,8),"Live reversal allowed");
            p.getInventory().add(new ItemStack(item("hot_billet")));
            h.assertTrue(panel.clickMenuButton(p,3),"Cannot load stock");
        });
        h.runAtTickTime(300,()->{
            h.assertTrue(p.containerMenu.clickMenuButton(p,6),"No emergency stop");
            h.assertTrue(!p.containerMenu.clickMenuButton(p,4),"Cannot bypass latch");
        });
        h.runAtTickTime(320,()->{
            var panel=p.containerMenu;
            h.assertTrue(speed(level,roll)==0 && !panel.clickMenuButton(p,1190),"Emergency stop or gap interlock");
            h.assertTrue(panel.clickMenuButton(p,7) && !panel.clickMenuButton(p,8),"Reset / loaded reversal");
        });
        h.runAtTickTime(325,()->{
            var panel=p.containerMenu;
            h.assertTrue(speed(level,roll)==0 && panel.clickMenuButton(p,4),"Reset restarted unexpectedly");
            h.assertTrue(panel.clickMenuButton(p,5),"Finish and stop");
        });
        h.runAtTickTime(395,()->{
            var panel=p.containerMenu;
            h.assertTrue(speed(level,roll)==0 && drops(level,exit,"workpiece")==1,"Expected custom gauge and idle stop");
            var e=level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,new net.minecraft.world.phys.AABB(exit).inflate(1),a->a.getItem().is(item("workpiece"))).getFirst();
            h.assertTrue(e.getItem().getHoverName().getString().contains("16.5 mm"),"Lost custom gauge");
            var stack=e.getItem().copy();
            var remnant=stack.copy();
            var custom=net.minecraft.core.component.DataComponents.CUSTOM_DATA;
            net.minecraft.world.item.component.CustomData.update(custom,remnant,tag->
                    tag.getCompound("principia:workpiece").putBoolean("remnant",true));
            h.assertTrue(!ItemStack.isSameItemSameComponents(stack,remnant)
                    && remnant.getHoverName().getString().startsWith("厚钢板余料")
                    && !stack.getHoverName().getString().contains("余料"),"Lost remnant distinction");
            var foil=remnant.copy();
            net.minecraft.world.item.component.CustomData.update(custom,foil,tag->{
                var piece=tag.getCompound("principia:workpiece");
                piece.putInt("gauge",1);
                piece.putInt("units",8);
            });
            h.assertTrue(foil.getHoverName().getString().equals("钢箔余料 · 0.1 mm · 8 mm"),"Foil geometry");
            h.assertTrue(foil.getTooltipLines(Item.TooltipContext.EMPTY,p,net.minecraft.world.item.TooltipFlag.NORMAL)
                    .stream().anyMatch(line->line.getString().contains("0.628 g")),"Foil mass");
            // Optional two-boot check on the same isolated GameTest world, outside the reset volume.
            String pass=System.getProperty("principia.test.restart", "");
            if (!pass.isEmpty()) {
                // The GameTest origin is randomized for each JVM. Keep the fixture in one known chunk.
                BlockPos store=new BlockPos(Integer.getInteger("principia.test.x", 8), 6, Integer.getInteger("principia.test.z", 8));
                level.getChunkAt(store);
                BlockPos buffer=store.above(4);
                if (pass.equals("write")) {
                    h.assertTrue(level.isEmptyBlock(store),"Restart fixture occupied");
                    level.setBlockAndUpdate(store,Blocks.CHEST.defaultBlockState());
                    var box=(net.minecraft.world.level.block.entity.ChestBlockEntity)level.getBlockEntity(store);
                    box.setItem(0,stack.copy());
                    box.setItem(1,fullGoggles());
                    box.setChanged();
                    level.setBlockAndUpdate(buffer,net.minecraft.world.level.block.Block.byItem(item("belt")).defaultBlockState());
                    level.setBlockAndUpdate(buffer.west(),power);
                    var input=level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK,buffer,Direction.UP);
                    h.assertTrue(input!=null && input.insertItem(0,remnant.copy(),false).isEmpty(),"Restart belt rejected plate");
                    level.removeBlock(buffer.west(),false);
                    System.out.println("PRINCIPIA RESTART: stored 16.5 mm plate at "+store);
                } else if (pass.equals("read")) {
                    h.assertTrue(level.getBlockEntity(store) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity,"Missing chest on restart at "+store);
                    var box=(net.minecraft.world.level.block.entity.ChestBlockEntity)level.getBlockEntity(store);
                    h.assertTrue(ItemStack.matches(stack,box.getItem(0)),"Plate parameters changed after restart");
                    h.assertTrue(ItemStack.matches(fullGoggles(),box.removeItemNoUpdate(1)),"Changed goggles after restart");
                    var hand=p.getMainHandItem();
                    p.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
                    var hit=new BlockHitResult(Vec3.atCenterOf(buffer),Direction.UP,buffer,false);
                    level.getBlockState(buffer).useWithoutItem(level,p,hit);
                    int slot=p.getInventory().findSlotMatchingItem(remnant);
                    h.assertTrue(slot>=0 && ItemStack.matches(remnant,p.getInventory().removeItemNoUpdate(slot)),"Belt lost custom plate on restart");
                    p.setItemInHand(InteractionHand.MAIN_HAND,hand);
                    level.removeBlock(buffer,false);
                    e.setItem(box.removeItemNoUpdate(0));
                    level.removeBlock(store,false);
                    System.out.println("PRINCIPIA RESTART: reloaded plate for reverse pass");
                }
            }
            e.setNoPickUpDelay();
            e.playerTouch(p);
            int slot=p.getInventory().findSlotMatchingItem(stack);
            h.assertTrue(slot>=0 && !e.isAlive(),"Could not pick up custom plate");
            var chest=new net.minecraft.world.level.block.entity.ChestBlockEntity(roll,Blocks.CHEST.defaultBlockState());
            chest.setItem(0,p.getInventory().removeItemNoUpdate(slot));
            var saved=chest.saveWithoutMetadata(level.registryAccess());
            var reloaded=new net.minecraft.world.level.block.entity.ChestBlockEntity(roll,Blocks.CHEST.defaultBlockState());
            reloaded.loadWithComponents(saved,level.registryAccess());
            var recovered=reloaded.removeItemNoUpdate(0);
            h.assertTrue(ItemStack.matches(stack,recovered),"Changed parameters in chest save/load");
            var drop=new net.minecraft.world.entity.item.ItemEntity(level,exit.getX()+.5,exit.getY()+.3,exit.getZ()+.5,recovered);
            drop.setDeltaMovement(Vec3.ZERO); drop.setNoPickUpDelay(); level.addFreshEntity(drop);
            h.assertTrue(panel.clickMenuButton(p,8) && panel.clickMenuButton(p,0) && panel.clickMenuButton(p,4),"Reverse for second pass");
            h.assertTrue(panel.clickMenuButton(p,9),"Enable intake");
        });
        h.runAtTickTime(465,()->{
            h.assertTrue(speed(level,roll)<0 && drops(level,exit,"workpiece")==0,"Reverse auto feed did not eat plate");
            h.assertTrue(level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,new net.minecraft.world.phys.AABB(roll.north()).inflate(.4),a->a.getItem().is(item("steel_plate_10mm"))).size()==1,"Wrong exit after second pass");
            h.assertTrue(p.containerMenu.clickMenuButton(p,5),"Stop");
        });
        h.runAtTickTime(471,()->{
            var panel=p.containerMenu;
            h.assertTrue(panel.clickMenuButton(p,8) && panel.clickMenuButton(p,1199),"19.9 setting");
            var port=level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK,roll,Direction.NORTH);
            ItemStack test=new ItemStack(item("hot_billet"),2);
            h.assertTrue(port!=null && port.insertItem(0,test,true).getCount()==2,"Feeding when stopped");
            h.assertTrue(panel.clickMenuButton(p,4) && port.insertItem(0,test,true).getCount()==1 && test.getCount()==2,"Simulated insert mutated stack");
            h.assertTrue(port.insertItem(0,new ItemStack(item("steel_plate_10mm")),false).getCount()==1,"Accepted too thin stock");
            level.setBlockAndUpdate(roll.north(),Blocks.HOPPER.defaultBlockState().setValue(net.minecraft.world.level.block.HopperBlock.FACING,Direction.SOUTH));
            var hopper=(net.minecraft.world.level.block.entity.HopperBlockEntity)level.getBlockEntity(roll.north());
            hopper.setItem(0,test);
            level.setBlockAndUpdate(exit,Blocks.STONE.defaultBlockState());
        });
        h.runAtTickTime(537,()->{
            var hopper=(net.minecraft.world.level.block.entity.HopperBlockEntity)level.getBlockEntity(roll.north());
            h.assertTrue(hopper.getItem(0).getCount()==1,"Hopper failed or overfed blocked mill");
            // Manual recovery must disable the intake before the hopper can refill it.
            p.containerMenu.clickMenuButton(p,2);
            h.assertTrue(p.getInventory().items.stream().anyMatch(s -> s.is(item("workpiece")) && s.getHoverName().getString().contains("19.9 mm")),"19.9 rounded to 20 or lost");
        });
        h.runAtTickTime(552,()->{
            var hopper=(net.minecraft.world.level.block.entity.HopperBlockEntity)level.getBlockEntity(roll.north());
            h.assertTrue(hopper.getItem(0).getCount()==1,"Manual recovery immediately refilled the mill");
            var panel=p.containerMenu;
            // Keep one billet and the 19.9 plate so the next lower gauge is unambiguous.
            for (int i=0;i<p.getInventory().items.size();i++)
                if (p.getInventory().items.get(i).is(item("steel_plate_20mm"))) p.getInventory().setItem(i,ItemStack.EMPTY);
            h.assertTrue(panel.clickMenuButton(p,10) && panel.clickMenuButton(p,1165) && panel.clickMenuButton(p,3),"Select custom plate for reroll");
            h.assertTrue(panel.clickMenuButton(p,6),"Pause reroll");
        });
        h.runAtTickTime(560,()->{
            var inv=p.getInventory();
            int count=inv.countItem(item("workpiece"));
            p.containerMenu.clickMenuButton(p,2);
            h.assertTrue(inv.countItem(item("workpiece"))==count+1,"Interrupted reroll did not return the input plate");
            p.closeContainer();
            inv.clearContent();
            inv.setItem(1,new ItemStack(item("hand_shear")));
            openShear(p,new ItemStack(item("hot_billet")));
            h.assertTrue(p.containerMenu==p.inventoryMenu,"25 mm stock sheared");
            inv.setItem(1,ItemStack.EMPTY);
            openShear(p,new ItemStack(item("steel_plate_10mm")));
            h.assertTrue(p.containerMenu==p.inventoryMenu,"Missing tool allowed");
            inv.setItem(1,new ItemStack(item("hand_shear")));
            openShear(p,new ItemStack(item("steel_plate_10mm")));
            var shear=p.containerMenu;
            inv.setItem(1,ItemStack.EMPTY);
            h.assertTrue(!shear.clickMenuButton(p,500),"Tool removed after preview");
            inv.setItem(1,new ItemStack(item("hand_shear")));
            h.assertTrue(shear!=p.inventoryMenu && !shear.clickMenuButton(p,0) && !shear.clickMenuButton(p,2500)
                    && !shear.clickMenuButton(p,2501),"Invalid position accepted");
            for(int i=2;i<36;i++) inv.setItem(i,new ItemStack(net.minecraft.world.item.Items.STONE,64));
            h.assertTrue(!shear.clickMenuButton(p,500) && inv.countItem(item("steel_plate_10mm"))==1,"Full bag lost input");
            for(int i=2;i<36;i++) inv.setItem(i,ItemStack.EMPTY);
            h.assertTrue(shear.clickMenuButton(p,500) && !shear.clickMenuButton(p,500),"Repeated cut command");
            h.assertTrue(inv.countItem(item("cut_steel_plate_10mm"))==1 && inv.countItem(item("long_steel_plate"))==1
                    && p.getMainHandItem().getHoverName().getString().contains("2000 mm"),"First cut not 500 + 2000");
            ItemStack first=p.getMainHandItem().copy();
            for(int n=1;n<4;n++) {
                h.assertTrue(shear.clickMenuButton(p,(n<<18)+500),"Cut failed: "+n);
                h.assertTrue(!ItemStack.isSameItemSameComponents(first,p.getMainHandItem()),"Different lengths stack");
            }
            h.assertTrue(inv.countItem(item("cut_steel_plate_10mm"))==5 && inv.countItem(item("long_steel_plate"))==0
                    && p.getMainHandItem().getComponentsPatch().isEmpty(),"Expected 5 plain catalogue IDs");
            p.closeContainer();
            h.assertTrue(!shear.clickMenuButton(p,(4<<18)+200),"Closed shear still valid");
            openShear(p,new ItemStack(item("steel_plate_10mm"),2));
            h.assertTrue(p.containerMenu.clickMenuButton(p,500) && inv.countItem(item("steel_plate_10mm"))==1
                    && inv.items.stream().anyMatch(s->ItemStack.matches(first,s)),"Stacked input or identical lengths broken");
            h.assertTrue(p.containerMenu.clickMenuButton(p,(1<<18)+500) && inv.countItem(item("steel_plate_10mm"))==1
                    && inv.items.stream().anyMatch(s->s.is(item("long_steel_plate")) && s.getHoverName().getString().contains("1500 mm")),"Lost track of tail with stacked source");
            p.closeContainer();
            openShear(p,new ItemStack(item("steel_plate_20mm")));
            h.assertTrue(p.containerMenu.clickMenuButton(p,500) && inv.countItem(item("cut_steel_plate_20mm"))==1
                    && p.getMainHandItem().getHoverName().getString().contains("750 mm"),"alpha.3 20 mm plate migration");
            p.closeContainer();
            var old=new ItemStack(item("rolled_steel"));
            net.minecraft.world.item.component.CustomData.update(net.minecraft.core.component.DataComponents.CUSTOM_DATA,old,t->t.putInt("principia_gauge",165));
            openShear(p,old);
            h.assertTrue(p.containerMenu.clickMenuButton(p,500) && p.getMainHandItem().is(item("workpiece"))
                    && p.getMainHandItem().getHoverName().getString().contains("1015.152"),"Legacy non-standard plate shortened or rounded");
            p.closeContainer();
            inv.clearContent(); inv.setItem(1,new ItemStack(item("hand_shear")));
            openShear(p,new ItemStack(item("steel_plate_10mm")));
            h.assertTrue(p.containerMenu.clickMenuButton(p,200),"Cut 200");
            for(int n=1;n<=4;n++) h.assertTrue(p.containerMenu.clickMenuButton(p,(n<<18)+500),"Cut 2300");
            var tail=p.getMainHandItem();
            h.assertTrue(inv.countItem(item("cut_steel_plate_10mm"))==4 && inv.countItem(item("workpiece"))==2
                    && tail.is(item("workpiece")) && tail.getHoverName().getString().contains("300 mm"),"Wrong remainder");
            p.closeContainer();
            level.removeBlock(exit,false);
            var hopper=(net.minecraft.world.level.block.entity.HopperBlockEntity)level.getBlockEntity(roll.north());
            hopper.clearContent(); level.removeBlock(roll.north(),false);
            for(var e:level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,new net.minecraft.world.phys.AABB(roll).inflate(4))) e.discard();
            var hit=new BlockHitResult(Vec3.atCenterOf(roll),Direction.UP,roll,false);
            var saved=ItemStack.parse(level.registryAccess(),tail.save(level.registryAccess())).orElseThrow();
            use(p,roll,null,false);
            var panel=p.containerMenu;
            h.assertTrue(panel.clickMenuButton(p,7) && panel.clickMenuButton(p,1050) && panel.clickMenuButton(p,4),"Reset for reroll");
            p.closeContainer();
            p.setItemInHand(InteractionHand.MAIN_HAND,saved);
            p.gameMode.useItemOn(p,level,saved,InteractionHand.MAIN_HAND,hit);
            h.assertTrue(p.getMainHandItem().isEmpty(),"Hand feed of 300 mm offcut did not consume input");
        });
        h.runAtTickTime(650,()->{
            var entities=level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,new net.minecraft.world.phys.AABB(exit).inflate(1),e -> e.getItem().is(item("workpiece")));
            h.assertTrue(entities.size()==1,"Rerolled offcut not ejected");
            var result=entities.getFirst().getItem();
            var text=result.getHoverName().getString();
            var tag=result.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA).copyTag().getCompound("principia:workpiece");
            h.assertTrue(result.getCount()==1 && text.contains("5.0 mm") && text.contains("600 mm") && tag.getInt("units")==30000,"Offcut gained mass: "+text);
            entities.getFirst().discard();
            // Add one gear, roll and two supported bearings to the existing lower drive.
            for (int x=-2;x<=1;x++) {
                var q=roll.offset(x,0,0);
                level.setBlockAndUpdate(q.above(2),level.getBlockState(q));
            }
            for (int x:new int[]{-1,1}) level.setBlockAndUpdate(roll.offset(x,2,-1),frame);
            use(p,roll,null,false);
            h.assertTrue(p.containerMenu.clickMenuButton(p,1),"Lower 20 mm gap");
            p.closeContainer();
            use(p,roll.above(2),null,false);
            h.assertTrue(p.containerMenu.clickMenuButton(p,0),"Upper 10 mm gap");
            p.closeContainer();
            use(p,roll,"hot_billet",false);
        });
        BlockPos middle=roll.above(), top=roll.above(2), upperExit=middle.north();
        h.runAtTickTime(700,()->{
            h.assertTrue(speed(level,roll)>0 && speed(level,middle)<0 && speed(level,top)>0,"Bad three-roll kinematics");
            var plates=level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new net.minecraft.world.phys.AABB(exit),e->e.getItem().is(item("steel_plate_20mm")));
            h.assertTrue(plates.size()==1 && plates.getFirst().getItem().getCount()==1,"No 20 mm lower pass at +Z");
            var plate=plates.getFirst().getItem().copy(); plates.getFirst().discard();
            level.setBlockAndUpdate(upperExit,Blocks.STONE.defaultBlockState());
            p.setItemInHand(InteractionHand.MAIN_HAND,plate);
            plate.useOn(new UseOnContext(p,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(top),Direction.SOUTH,top,false)));
            h.assertTrue(p.getMainHandItem().isEmpty(),"Upper nip did not accept 20 mm plate");
        });
        h.runAtTickTime(780,()->{
            int indicator=level.getBlockEntity(middle).getUpdateTag(level.registryAccess()).getInt("indicator");
            h.assertTrue(indicator==-10 && drops(level,upperExit,"steel_plate_10mm")==0,"Upper pass failed at -Z: indicator="+indicator);
            level.removeBlock(upperExit,false);
        });
        h.runAtTickTime(794,()->{
            var plates=level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new net.minecraft.world.phys.AABB(roll.north()),e->e.getItem().is(item("steel_plate_10mm")));
            h.assertTrue(plates.size()==1 && drops(level,roll,"steel_plate_10mm")==1,"No unique 10 mm return plate at -Z");
            plates.getFirst().discard();
            var high=new BlockHitResult(Vec3.atCenterOf(middle).add(0,.3,.5),Direction.SOUTH,middle,false);
            var low=new BlockHitResult(Vec3.atCenterOf(middle).add(0,-.3,.5),Direction.SOUTH,middle,false);
            level.getBlockState(middle).useWithoutItem(level,p,high);
            h.assertTrue(p.containerMenu.stillValid(p) && p.containerMenu.clickMenuButton(p,9),"Upper half menu");
            var south=level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK,middle,Direction.SOUTH);
            var north=level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK,middle,Direction.NORTH);
            var test=new ItemStack(item("steel_plate_20mm"));
            h.assertTrue(!north.insertItem(0,test,true).isEmpty() && south.insertItem(0,test,true).isEmpty(),"Wrong shared hopper port");
            h.assertTrue(south.insertItem(0,test,false).isEmpty(),"Upper feed refused");
            p.closeContainer();
            level.getBlockState(middle).useWithoutItem(level,p,low);
            h.assertTrue(p.containerMenu.clickMenuButton(p,1),"Lower half selected occupied upper nip");
            h.assertTrue(p.containerMenu.clickMenuButton(p,6),"Emergency from lower");
        });
        h.runAtTickTime(802,()->{
            h.assertTrue(speed(level,top)==0 && speed(level,roll)==0,"Train brake failed");
            p.closeContainer();
            use(p,top,null,false);
            h.assertTrue(!p.containerMenu.clickMenuButton(p,4) && p.containerMenu.clickMenuButton(p,7),"Upper emergency latch");
            h.assertTrue(p.containerMenu.clickMenuButton(p,4),"Shared restart");
            p.closeContainer();
            use(p,roll,null,false);
            h.assertTrue(p.containerMenu.clickMenuButton(p,5),"Finish via idle lower nip");
        });
        h.runAtTickTime(890,()->{
            h.assertTrue(speed(level,top)==0 && drops(level,roll,"steel_plate_10mm")==1,"Finish stopped before upper completed");
            h.assertTrue(!p.containerMenu.clickMenuButton(p,8),"Individual reverse on shared train");
            h.assertTrue(p.containerMenu.clickMenuButton(p,4),"Start lower");
            p.closeContainer();
            var stock=new ItemStack(item("hot_billet"));
            p.setItemInHand(InteractionHand.MAIN_HAND,stock);
            var high=new BlockHitResult(Vec3.atCenterOf(middle).add(0,.3,.5),Direction.SOUTH,middle,false);
            stock.useOn(new UseOnContext(p,InteractionHand.MAIN_HAND,high));
            h.assertTrue(p.getMainHandItem().isEmpty(),"Shared roll hand feed");
            int beforeReturn=p.getInventory().countItem(item("hot_billet"));
            p.setShiftKeyDown(true);
            level.getBlockState(middle).useWithoutItem(level,p,high);
            h.assertTrue(p.getInventory().countItem(item("hot_billet"))==beforeReturn+1,"Middle upper half refund");
            p.setShiftKeyDown(false);
            String up=observe(h,level,middle,.3,15), down=observe(h,level,middle,-.3,8);
            h.assertTrue(up.contains("上道") && up.contains("入口 +Z") && up.contains("出口 -Z") && up.contains("整链折算"),"Upper path "+up);
            h.assertTrue(down.contains("下道") && down.contains("入口 -Z") && down.contains("出口 +Z") && !down.contains("RPM"),"Lower path "+down);
            h.assertTrue(!observe(h,level,roll,0,16).contains("RPM"),"Optical module selected tachometer");
            String only=observe(h,level,roll,0,2);
            h.assertTrue(only.contains("RPM") && !only.contains("出口") && !only.contains("辊隙") && !only.contains("整链") && !only.contains("光面"),"Module isolation");
            h.assertTrue(observe(h,level,roll,0,0).isEmpty(),"Unfitted goggles emitted data");
            try {
                var held=Class.forName("principia.Observation").getDeclaredMethod("held",net.minecraft.world.entity.player.Player.class);
                held.setAccessible(true);
                var old=p.getMainHandItem();
                String[] ids={"tachometer","torque_meter","power_meter"};
                String[] units={"RPM","kN·m","kW"};
                for(int i=0;i<ids.length;i++) {
                    p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,new ItemStack(item(ids[i])));
                    String value=observe(h,level,roll,0,(int)held.invoke(null,p));
                    h.assertTrue(value.contains(units[i]) && value.contains("测点") && value.contains("4 tick")
                            && value.contains("估算")==(i!=0) && !value.contains("出口"),"Meter "+ids[i]+value);
                }
                p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,old);
            } catch(ReflectiveOperationException ex) { throw new IllegalStateException(ex); }
            equip(h,p);
            System.out.println("PRINCIPIA GOGGLES: module exchange, creative equip, diagnostics and packet round trips passed");
            // Isolate the belt fixture: the upper return pass just ejected a loose 10 mm
            // plate where the new infeed goes. Raising the floor can push it onto the belt.
            p.getInventory().clearContent();
            for (var e:level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new net.minecraft.world.phys.AABB(roll).inflate(3))) e.discard();
            var belt=net.minecraft.world.level.block.Block.byItem(item("belt")).defaultBlockState();
            for (var q:java.util.List.of(roll.north(2),roll.north(),exit)) level.setBlockAndUpdate(q,belt);
            level.setBlockAndUpdate(roll.north(2).west(),power);
            level.setBlockAndUpdate(exit.west(),power);
            level.setBlockAndUpdate(exit.south(),Blocks.STONE.defaultBlockState());
            use(p,roll.north(2),"hot_billet",false);
            h.assertTrue(p.getMainHandItem().isEmpty(),"Manual belt feed");
        });
        h.runAtTickTime(957,()->{
            String state=observe(h,level,roll.north(),0,15);
            h.assertTrue(state.contains("带速") && state.contains("出口受阻 · 轧机未开自动送料") && state.contains("机械输送带"),"Disabled receiver accepted: "+state);
            use(p,roll,null,false);
            h.assertTrue(p.containerMenu.clickMenuButton(p,9),"Enable belt intake");
            p.closeContainer();
        });
        h.runAtTickTime(1040,()->{
            h.assertTrue(drops(level,exit,"steel_plate_20mm")==0 && observe(h,level,exit,0,8).contains("出口受阻 · 前方有方块"),"Belt bypassed wall");
            level.removeBlock(exit.south(),false);
        });
        h.runAtTickTime(1046,()->{
            h.assertTrue(drops(level,exit,"steel_plate_20mm")==1,"Conveyor did not deliver exactly one strip");
            var port=level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK,roll.north(),Direction.UP);
            var thin=new ItemStack(item("cut_steel_plate_10mm"));
            h.assertTrue(port!=null,"No belt handler");
            h.assertTrue(port.insertItem(0,thin,true).isEmpty(),"Belt simulation rejected on empty infeed");
            h.assertTrue(port.insertItem(0,thin,false).isEmpty(),"Simulation mutated belt");
            h.assertTrue(!port.insertItem(0,thin,false).isEmpty(),"Belt double insert");
        });
        var inlet=roll.north(2);
        var loose=new net.minecraft.world.entity.item.ItemEntity(level,inlet.getX()+.5,inlet.getY()+1.1,
                inlet.getZ()+.5,new ItemStack(item("hot_billet")));
        h.runAtTickTime(1082,()->{
            h.assertTrue(observe(h,level,roll.north(),0,8).contains("料厚 10.0 ≤ 辊隙 20.0 mm"),"Too-thin input passed");
            use(p,roll.north(),null,false);
            h.assertTrue(p.getInventory().countItem(item("cut_steel_plate_10mm"))==1,"Manual belt recovery");
            h.assertTrue(drops(level,inlet,"hot_billet")==0,"Uncollected billet before belt test at "+inlet);
            loose.setNoPickUpDelay(); loose.setDeltaMovement(Vec3.ZERO);
            h.assertTrue(level.addFreshEntity(loose) && drops(level,inlet,"hot_billet")==1,"Expected exactly one loose input");
        });
        h.runAtTickTime(1094,()->{
            int icon=level.getBlockEntity(inlet).getUpdateTag(level.registryAccess()).getInt("indicator");
            h.assertTrue((Math.abs(icon)&31)==1,"Input belt is not holding a billet");
            h.assertTrue(loose.isRemoved() && drops(level,inlet,"hot_billet")==0,"Loose billet still present after intake at "+inlet);
            h.assertTrue(level.removeBlock(inlet,false),"Failed to remove input belt");
        });
        h.runAtTickTime(1100,()->{
            int refunded=drops(level,inlet,"hot_billet");
            var local=level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new net.minecraft.world.phys.AABB(inlet),e->e.isAlive() && e.getItem().is(item("hot_billet")));
            h.assertTrue(refunded==1 && local.size()==1 && local.getFirst()!=loose,
                    "Belt dismantle at "+inlet+" refunded "+refunded+" nearby, "+local.size()+" at source");
            System.out.println("PRINCIPIA BELT: intake, backpressure, rolling, rejection, manual recovery and refund passed");
        });
        // A separate cross above the mill: each of the four corners belongs to a
        // different exit. Block all four, release only the upper one, recover the rest.
        var center=roll.above(7);
        var outer=java.util.List.of(center.above(),center.below(),center.north(),center.south());
        h.runAtTickTime(1102,()->{
            p.setPos(center.getX()+.5,center.getY(),center.getZ()-3.5);
            for (var q:java.util.List.of(center,center.above(),center.below(),center.north(),center.south())) {
                level.setBlockAndUpdate(q,level.getBlockState(roll));
                level.setBlockAndUpdate(q.west(2),teeth);
                for (int dx:new int[]{-1,1}) {
                    var end=q.offset(dx,0,0);
                    level.setBlockAndUpdate(end,level.getBlockState(roll.east()));
                    if (!q.equals(center)) level.setBlockAndUpdate(end.offset(q.subtract(center)),frame);
                }
            }
            var source=center.west(3);
            level.setBlockAndUpdate(source,power);
            use(p,source,"wrench",true); use(p,source,"wrench",true);
            for(int y:new int[]{-1,1}) for(int z:new int[]{-1,1})
                level.setBlockAndUpdate(center.offset(0,y,z),Blocks.STONE.defaultBlockState());
            for(var q:outer) {
                use(p,q,"hot_billet",false);
                h.assertTrue(p.getMainHandItem().isEmpty(),"Cross refused stock at "+q);
            }
        });
        // Four simultaneous reductions require 58.65 kN m of the 60 kN m available.
        h.runAtTickTime(1850,()->{
            for(var q:outer) {
                String view=observe(h,level,q,0,8);
                h.assertTrue(view.contains("出口被挡"),"Cross not waiting: "+view.substring(0,Math.min(view.length(),450)));
            }
            h.assertTrue(drops(level,center,"steel_plate_20mm")==0,"Cross escaped wall");
            level.removeBlock(center.above().south(),false);
        });
        h.runAtTickTime(1854,()->{
            h.assertTrue(drops(level,center,"steel_plate_20mm")==1,"Wrong cross delivery count");
            h.assertTrue(!observe(h,level,center.above(),0,8).contains("出口被挡"),"Wrong corner released");
            p.getInventory().clearContent();
            for(var q:outer.subList(1,4)) {
                h.assertTrue(observe(h,level,q,0,8).contains("出口被挡"),"Neighbour also released");
                use(p,q,null,true);
                // Keep the recovered plate out of the selected slot for the next empty-hand click.
                p.getInventory().selected++;
            }
            h.assertTrue(p.getInventory().countItem(item("steel_plate_20mm"))==3,"Cross recovery count");
            System.out.println("PRINCIPIA CROSS: four loaded gaps, one open corner and three manual recoveries passed");
            h.succeed();
        });
    }

    @SuppressWarnings("unchecked")
    private static void adjust(Player player,int id,int action,double ratio) {
        var buf=new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        try {
            var type=Class.forName("principia.mechanics.CvtMenu$Command");
            var create=type.getDeclaredConstructor(int.class,int.class,double.class);
            var field=type.getDeclaredField("CODEC");
            var handle=type.getDeclaredMethod("handle",Player.class);
            create.setAccessible(true); field.setAccessible(true); handle.setAccessible(true);
            var codec=(net.minecraft.network.codec.StreamCodec<net.minecraft.network.FriendlyByteBuf,Object>)field.get(null);
            codec.encode(buf,create.newInstance(id,action,ratio));
            handle.invoke(codec.decode(buf),player);
        } catch(ReflectiveOperationException ex) { throw new IllegalStateException(ex); }
        finally { buf.release(); }
    }

    @GameTest(template="empty",templateNamespace="principia_test",timeoutTicks=140)
    public static void variableDrive(GameTestHelper h) {
        var level=h.getLevel();
        var p=h.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.CREATIVE);
        String pass=System.getProperty("principia.test.restart", "");
        var site=h.absolutePos(new BlockPos(7,4,7));
        var cp=new ChunkPos(site);
        var box=new BlockPos(Math.clamp(site.getX(),cp.getMinBlockX()+1,cp.getMaxBlockX()-1),site.getY(),site.getZ());
        p.setPos(box.getX()+.5,box.getY(),box.getZ()-3.5);
        level.setBlockAndUpdate(box.below(),Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(box.east(),Blocks.STONE.defaultBlockState());
        use(p,box.below(),"cvt_plan",false);
        h.assertTrue(level.isEmptyBlock(box.west()),"Partial CVT bench");
        level.removeBlock(box.east(),false);
        use(p,box.below(),"cvt_plan",false);
        h.runAtTickTime(8,()->{
            use(p,box,null,false);
            var panel=p.containerMenu;
            h.assertTrue(panel.getClass().getSimpleName().equals("CvtMenu") && panel.stillValid(p),"Missing CVT menu");
            adjust(p,panel.containerId+1,0,2);
            adjust(p,panel.containerId,0,Double.NaN);
            adjust(p,panel.containerId,0,2.001);
            h.assertTrue(observe(h,level,box,0,3).contains("1.0000× → 1.0000×"),"Invalid command accepted");
            adjust(p,panel.containerId,0,4.0/3);
            adjust(p,panel.containerId,1,0);
            adjust(p,panel.containerId,0,.5);
        });
        h.runAtTickTime(14,()->{
            double ratio=shaftSpeed(level,box.east())/shaftSpeed(level,box.west());
            h.assertTrue(ratio>1 && ratio<4.0/3,"Expected live shift: "+ratio);
        });
        h.runAtTickTime(32,()->{
            double ratio=shaftSpeed(level,box.east())/shaftSpeed(level,box.west());
            h.assertTrue(Math.abs(ratio-4.0/3)<1e-12 && observe(h,level,box,0,3).contains("目标已锁"),"Exact locked ratio: "+ratio);
            adjust(p,p.containerMenu.containerId,2,0);
            level.removeBlock(box.west(),false);
            adjust(p,p.containerMenu.containerId,0,.5);
        });
        h.runAtTickTime(40,()->{
            h.assertTrue(shaftSpeed(level,box.east())==0 && observe(h,level,box,0,3).contains("1.3333× → 0.5000×"),"No power hold");
            level.setBlockAndUpdate(box.west(),net.minecraft.world.level.block.Block.byItem(item("motor")).defaultBlockState());
        });
        h.runAtTickTime(82,()->{
            h.assertTrue(Math.abs(shaftSpeed(level,box.east())/shaftSpeed(level,box.west())-.5)<1e-12,"No power recovery");
            var menu=p.containerMenu;
            level.removeBlock(box,false);
            level.setBlockAndUpdate(box,net.minecraft.world.level.block.Block.byItem(item("cvt")).defaultBlockState());
            h.assertTrue(!menu.stillValid(p),"Replaced box retained old menu");
            adjust(p,menu.containerId,0,2);
        });
        var store=new BlockPos(Integer.getInteger("principia.test.x",8),42,Integer.getInteger("principia.test.z",8));
        h.runAtTickTime(87,()->{
            h.assertTrue(observe(h,level,box,0,3).contains("1.0000× → 1.0000×"),"Replacement retained old command");
            if (pass.isEmpty()) return;
            // This fixture is outside the test arena. Hold a ticket during the ramp.
            level.setChunkForced(store.getX()>>4,store.getZ()>>4,true);
            level.getChunkAt(store);
            p.setPos(store.getX()+.5,store.getY(),store.getZ()-3.5);
            if (pass.equals("write")) {
                for (int i=-1;i<=1;i++) h.assertTrue(level.isEmptyBlock(store.east(i)),"Occupied CVT fixture");
                use(p,store.below(),"cvt_plan",false);
                use(p,store,null,false);
                adjust(p,p.containerMenu.containerId,0,4.0/3);
                adjust(p,p.containerMenu.containerId,1,0);
            }
        });
        h.runAtTickTime(115,()->{
            if (!pass.isEmpty()) {
                level.getChunkAt(store);
                level.setChunkForced(store.getX()>>4,store.getZ()>>4,false);
                double ratio=shaftSpeed(level,store.east())/shaftSpeed(level,store.west());
                h.assertTrue(Math.abs(ratio-4.0/3)<1e-12 && observe(h,level,store,0,3).contains("目标已锁"),"CVT restart "+pass+" ratio "+ratio);
                if (pass.equals("read")) for (int i=-1;i<=1;i++) level.removeBlock(store.east(i),false);
                System.out.println("PRINCIPIA RESTART: CVT locked 4/3 "+pass);
            }
            System.out.println("PRINCIPIA CVT: command codec, ramp, lock, power loss, resume and replacement passed");
            h.succeed();
        });
    }

    @GameTest(template="empty",templateNamespace="principia_test",timeoutTicks=520)
    public static void continuousStrip(GameTestHelper h) {
        var level=h.getLevel();
        var p=h.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.CREATIVE);
        String pass=System.getProperty("principia.test.restart", "");
        var site=pass.isEmpty() ? h.absolutePos(new BlockPos(7,4,7)) :
                new BlockPos(Integer.getInteger("principia.test.x",8)-32,52,Integer.getInteger("principia.test.z",8));
        var cp=new ChunkPos(site);
        var root=new BlockPos(Math.clamp(site.getX(),cp.getMinBlockX()+2,cp.getMaxBlockX()-4),
                site.getY(),Math.clamp(site.getZ(),cp.getMinBlockZ()+1,cp.getMaxBlockZ()-5));
        var owner=root.south(2);
        var last=root.south(4);
        var box=last.east(2);
        p.setPos(root.getX()+.5,root.getY(),root.getZ()-3.5);
        // Keep a separate ticket: the CVT fixture releases its own chunk at tick 115.
        if (!pass.isEmpty()) {
            level.setChunkForced(cp.x,cp.z,true);
            level.getChunkAt(root);
        }
        if (!pass.equals("read")) {
            h.assertTrue(level.isEmptyBlock(root),"Strip fixture occupied");
            level.setBlockAndUpdate(root.below(2),Blocks.STONE.defaultBlockState());
            use(p,root.below(2),"tandem_plan",true);
            p.getInventory().clearContent();
            h.assertTrue(level.getBlockState(box).is(net.minecraft.world.level.block.Block.byItem(item("cvt"))),"Missing strip drive");
            h.runAtTickTime(12,()->{
                use(p,root,"hot_billet",false);
                h.assertTrue(p.getMainHandItem().isEmpty(),"Strip feed rejected");
            });
        }
        h.runAtTickTime(194,()->{
            level.getChunkAt(root);
            String a=observe(h,level,owner,0,8), b=observe(h,level,last,0,8);
            h.assertTrue(a.contains("堆钢风险") && a.contains("80%") && b.contains("1.000 → 1.500") && b.contains("堆钢风险"),"Missing strip feedback: "+a+b);
            h.assertTrue(observe(h,level,last.north(),0,8).contains("连轧占用"),"Unreserved belt");
            for (var q:new BlockPos[]{last,last.north()}) {
                var cap=level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK,q,q==last ? Direction.NORTH : Direction.UP);
                var input=new ItemStack(item("hot_billet"));
                h.assertTrue(cap!=null && !cap.insertItem(0,input,true).isEmpty() && !cap.insertItem(0,input,false).isEmpty(),"Reserved lane accepted billet");
            }
            p.setPos(box.getX()+.5,box.getY(),box.getZ()+2.5);
            use(p,last,null,false);
            h.assertTrue(!p.containerMenu.clickMenuButton(p,2) && !p.containerMenu.clickMenuButton(p,1200),"Reserved lane released or adjusted");
            p.closeContainer();
            if (!pass.isEmpty()) System.out.println("PRINCIPIA RESTART: strip at 80%, reserved belt and last stand "+pass);
            if (pass.equals("write")) {
                level.setChunkForced(cp.x,cp.z,false);
                h.succeed();
                return;
            }
            use(p,box,null,false);
            adjust(p,p.containerMenu.containerId,0,1.8);
        });
        if (pass.equals("write")) return;
        h.runAtTickTime(240,()->{
            String s=observe(h,level,owner,0,8);
            h.assertTrue(s.contains("拉紧风险"),"Missing overspeed hold "+s);
            adjust(p,p.containerMenu.containerId,0,1.5);
            p.setPos(root.getX()+.5,root.getY(),root.getZ()-3.5);
        });
        h.runAtTickTime(430,()->{
            var results=level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new net.minecraft.world.phys.AABB(last.south()).inflate(3),e->e.isAlive() && e.getItem().is(item("workpiece")));
            h.assertTrue(results.size()==1 && results.getFirst().getItem().getCount()==1,"Expected one whole plate: "+results+observe(h,level,owner,0,8));
            var tag=results.getFirst().getItem().get(net.minecraft.core.component.DataComponents.CUSTOM_DATA).copyTag().getCompound("principia:workpiece");
            h.assertTrue(tag.getInt("gauge")==80 && tag.getInt("units")==250000,"Strip volume changed: "+tag);
            if (pass.equals("read")) {
                results.getFirst().discard();
                for (int x=-2;x<=4;x++) for (int y=-1;y<=2;y++) for (int z=-1;z<=5;z++) {
                    var q=root.offset(x,y,z);
                    if (BuiltInRegistries.BLOCK.getKey(level.getBlockState(q).getBlock()).getNamespace().equals("principia")) level.removeBlock(q,false);
                }
                level.removeBlock(root.below(2),false);
                level.setChunkForced(cp.x,cp.z,false);
            }
            System.out.println("PRINCIPIA STRIP: 1.0 pileup, 1.8 tension, 1.5 recovery, one 8 x 3125 mm plate");
            h.succeed();
        });
    }

    @GameTest(template="empty",templateNamespace="principia_test",timeoutTicks=270)
    public static void sharedRecovery(GameTestHelper h) {
        multiLine(h,true);
    }

    @GameTest(template="empty",templateNamespace="principia_test",timeoutTicks=520)
    public static void multiStandStrip(GameTestHelper h) {
        multiLine(h,false);
    }

    private static void multiLine(GameTestHelper h,boolean recover) {
        var level=h.getLevel();
        var p=h.makeMockServerPlayerInLevel();
        p.setGameMode(GameType.CREATIVE);
        var operator=h.makeMockServerPlayerInLevel();
        operator.setGameMode(GameType.CREATIVE);
        String pass=recover ? "" : System.getProperty("principia.test.restart", "");
        var site=pass.isEmpty() ? h.absolutePos(new BlockPos(7,4,7)) :
                new BlockPos(Integer.getInteger("principia.test.x",8)-64,52,Integer.getInteger("principia.test.z",8));
        var cp=new ChunkPos(site);
        var root=new BlockPos(Math.clamp(site.getX(),cp.getMinBlockX()+2,cp.getMaxBlockX()-4),
                site.getY(),Math.clamp(site.getZ(),cp.getMinBlockZ()+1,cp.getMaxBlockZ()-5));
        var middle=root.south(2);
        var last=root.south(4);
        var box=last.east(2);
        p.setPos(root.getX()+.5,root.getY(),root.getZ()-3.5);
        if (!pass.isEmpty()) {
            level.setChunkForced(cp.x,cp.z,true);
            level.getChunkAt(root);
        }
        if (!pass.equals("read")) {
            h.assertTrue(level.isEmptyBlock(root),"Multi-stand fixture occupied");
            level.setBlockAndUpdate(root.below(2),Blocks.STONE.defaultBlockState());
            p.setItemInHand(InteractionHand.OFF_HAND,new ItemStack(item("steel_plate_10mm")));
            use(p,root.below(2),"tandem_plan",true);
            h.assertTrue(p.getOffhandItem().is(item("steel_plate_10mm")),"Plan consumed sample");
            p.getInventory().clearContent();
            for (var q:new BlockPos[]{middle.east(2),box})
                h.assertTrue(level.getBlockState(q).is(net.minecraft.world.level.block.Block.byItem(item("cvt"))),"Missing multi-stand CVT");
            h.runAtTickTime(12,()->{
                use(p,root,"steel_plate_10mm",false);
                h.assertTrue(p.getMainHandItem().isEmpty(),"10 mm feed failed");
            });
            h.runAtTickTime(80,()->{
                String a=observe(h,level,root,0,8);
                h.assertTrue(a.contains("48%") && a.contains("1.000 → 1.667"),"First span mismatch: "+a);
                operator.setPos(box.getX()+.5,box.getY(),box.getZ()+2.5);
                use(operator,middle.east(2),null,false);
                adjust(operator,operator.containerMenu.containerId,0,5.0/3);
                operator.closeContainer();
            });
        }
        h.runAtTickTime(184,()->{
            String a=observe(h,level,root,0,8);
            h.assertTrue(a.contains("88%") && a.contains("堆钢风险"),"Missing three-stand hold: "+a);
            for (var q:new BlockPos[]{root,middle,last}) {
                String s=observe(h,level,q,0,8);
                h.assertTrue(s.contains("3架 2→3") && s.contains("0.600 → 1.200"),"Wrong problem span: "+s);
            }
            for (var q:new BlockPos[]{root.south(),last.north()})
                h.assertTrue(observe(h,level,q,0,8).contains("连轧占用"),"Unreserved conveyor at "+q);
            operator.setPos(box.getX()+.5,box.getY(),box.getZ()+2.5);
            for (var q:new BlockPos[]{middle,last}) {
                use(operator,q,null,false);
                h.assertTrue(!operator.containerMenu.clickMenuButton(operator,2) && !operator.containerMenu.clickMenuButton(operator,1005),"Reserved stand edited");
                operator.closeContainer();
            }
            if (!pass.isEmpty()) System.out.println("PRINCIPIA RESTART: three stands at 88%, both belts reserved "+pass);
            if (pass.equals("write")) {
                level.setChunkForced(cp.x,cp.z,false);
                h.succeed();
                return;
            }
            if (recover) {
                operator.setPos(root.getX()+.5,root.getY(),root.getZ()+1.5);
                use(p,root,null,false);
                use(operator,root,null,false);
                var first=p.containerMenu;
                var second=operator.containerMenu;
                h.assertTrue(first!=p.inventoryMenu && second!=operator.inventoryMenu && first!=second,"Missing shared panels");
                for (int i=0;i<36;i++) p.getInventory().setItem(i,new ItemStack(Blocks.STONE,64));
                boolean full=first.clickMenuButton(p,2);
                h.assertTrue(observe(h,level,last.north(),0,8).contains("连轧占用"),"Full inventory released the strip");
                p.getInventory().setItem(1,ItemStack.EMPTY);
                boolean won=second.clickMenuButton(operator,2);
                boolean duplicate=first.clickMenuButton(p,2);
                h.assertTrue(won && operator.getInventory().countItem(item("steel_plate_10mm"))==1
                        && p.getInventory().countItem(item("steel_plate_10mm"))==0,"Wrong recovered owner or count");
                for (var q:new BlockPos[]{root.south(),last.north()})
                    h.assertTrue(!observe(h,level,q,0,8).contains("连轧占用"),"Reservation leaked at "+q);
                var upper=level.getBlockState(root.above());
                level.removeBlock(root.above(),false);
                level.setBlockAndUpdate(root.above(),upper);
                boolean stale=first.stillValid(p) || second.stillValid(operator) || first.clickMenuButton(p,1005);
                h.assertTrue(!full && !duplicate && !stale,"Unexpected success: full="+full+" duplicate="+duplicate+" stale="+stale);
                return;
            }
            use(operator,box,null,false);
            adjust(operator,operator.containerMenu.containerId,0,2);
            operator.closeContainer();
            p.setPos(root.getX()+.5,root.getY(),root.getZ()-3.5);
        });
        if (pass.equals("write")) return;
        if (recover) {
            h.runAtTickTime(230,()->{
                h.assertTrue(drops(level,middle,"steel_plate_10mm")==0 && drops(level,middle,"workpiece")==0
                        && operator.getInventory().countItem(item("steel_plate_10mm"))==1,"Delayed duplicate after recovery");
                System.out.println("PRINCIPIA SHARED: full inventory, competing take, belt release and stale menus passed");
                h.succeed();
            });
            return;
        }
        h.runAtTickTime(430,()->{
            var results=level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new net.minecraft.world.phys.AABB(last.south()).inflate(3),e->e.isAlive() && e.getItem().is(item("workpiece")));
            h.assertTrue(results.size()==1 && results.getFirst().getItem().getCount()==1,"Expected one whole plate: "+results+observe(h,level,root,0,8));
            var tag=results.getFirst().getItem().get(net.minecraft.core.component.DataComponents.CUSTOM_DATA).copyTag().getCompound("principia:workpiece");
            h.assertTrue(tag.getInt("gauge")==40 && tag.getInt("units")==250000,"Multi-stand strip volume changed: "+tag);
            if (pass.equals("read")) {
                results.getFirst().discard();
                for (int x=-2;x<=4;x++) for (int y=-1;y<=2;y++) for (int z=-1;z<=5;z++) {
                    var q=root.offset(x,y,z);
                    if (BuiltInRegistries.BLOCK.getKey(level.getBlockState(q).getBlock()).getNamespace().equals("principia")) level.removeBlock(q,false);
                }
                level.removeBlock(root.below(2),false);
                level.setChunkForced(cp.x,cp.z,false);
            }
            System.out.println("PRINCIPIA MULTI: 48%, 5/3, 88%, 2x, one 4 x 6250 mm plate");
            h.succeed();
        });
    }
}
