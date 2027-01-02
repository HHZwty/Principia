package principia;

import industry.foundation.Axis;
import industry.foundation.Pos;

import industry.core.*;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import static principia.ComponentType.*;
import static principia.FactoryData.*;

final class MillTool extends Item {
    enum Mode { BUILD, CVT_PLAN, TANDEM_PLAN, ROTARY_PLAN, INSPECT, FEED, SHEAR }
    private final Mode mode;
    @Override public Component getName(ItemStack stack) {
        if (mode!=Mode.FEED) return super.getName(stack);
        Steel s=Steel.read(stack);
        if (s!=null && (stack.is(Principia.LONG.get()) || stack.is(Principia.WORKPIECE.get()) || stack.is(Principia.CUSTOM.get())))
            return Component.literal(s.label()+" · "+Steel.mm(s.gauge())+" mm · "+s.lengthText()+" mm");
        return super.getName(stack);
    }
    @Override public void appendHoverText(ItemStack stack, TooltipContext context, java.util.List<Component> lines,
                                           net.minecraft.world.item.TooltipFlag flag) {
        if (mode==Mode.BUILD) {
            lines.add(Component.literal("右键平地搭轧机 · 预留 5 × 3 × 2 格"));
            lines.add(Component.literal("主手右键空气领取《第一块钢板》").withStyle(net.minecraft.ChatFormatting.AQUA));
            return;
        }
        if (mode==Mode.CVT_PLAN) {
            lines.add(Component.literal("右键平地 · 电机 → 变速箱 → 飞轮 · 潜行搭负载台"));
            lines.add(Component.literal("空手右键中间箱体调速 · 黄入青出 · 可输入 4/3").withStyle(net.minecraft.ChatFormatting.AQUA));
            return;
        }
        if (mode==Mode.TANDEM_PLAN) {
            lines.add(Component.literal("右键平地 · 6 × 7 × 4 · 北进南出 · 自动接料"));
            lines.add(Component.literal("单动力源 · 25 → 20 → 15 → 10 mm · 整件交接").withStyle(net.minecraft.ChatFormatting.AQUA));
            lines.add(Component.literal("潜行右键 · 7 × 7 × 4 · 连轧试车 · 末架调到 3/2").withStyle(net.minecraft.ChatFormatting.GOLD));
            lines.add(Component.literal("副手持 10 mm 长钢板潜行搭建 · 三架同咬 · 5/3 和 2").withStyle(net.minecraft.ChatFormatting.AQUA));
            return;
        }
        if (mode==Mode.ROTARY_PLAN) {
            lines.add(Component.literal("右键平地 · 5 × 3 × 2 · 下送料，上刀轴 · 同速 500 mm"));
            lines.add(Component.literal("整对换为细齿轮：下 60，上 30 → 250 mm").withStyle(net.minecraft.ChatFormatting.AQUA));
            return;
        }
        if (mode==Mode.SHEAR) {
            lines.add(Component.literal("放在背包内，主手持钢板右键空气剪切").withStyle(net.minecraft.ChatFormatting.AQUA));
            lines.add(Component.literal("最大厚度 20 mm · 整毫米定尺 · 零切缝"));
            return;
        }
        if (mode!=Mode.FEED) return;
        Steel s=Steel.read(stack);
        if (s==null) { lines.add(Component.literal("缺少有效工件参数").withStyle(net.minecraft.ChatFormatting.RED)); return; }
        lines.add(Component.literal(s.dimensions()).withStyle(net.minecraft.ChatFormatting.AQUA));
        lines.add(Component.literal(s.massText()+"  ·  1050 °C  ·  单件").withStyle(net.minecraft.ChatFormatting.GRAY));
        if (s.gauge()!=Steel.BILLET) lines.add(Component.literal("背包带手动剪板器，主手持板右键空气").withStyle(net.minecraft.ChatFormatting.GOLD));
    }
    @Override public net.minecraft.world.InteractionResultHolder<ItemStack> use(net.minecraft.world.level.Level level,Player player,net.minecraft.world.InteractionHand hand) {
        ItemStack held=player.getItemInHand(hand);
        if (mode==Mode.BUILD && hand==net.minecraft.world.InteractionHand.MAIN_HAND && player.isCreative()) {
            if (!level.isClientSide()) FieldGuide.give(player);
            return net.minecraft.world.InteractionResultHolder.sidedSuccess(held,level.isClientSide());
        }
        if (hand!=net.minecraft.world.InteractionHand.MAIN_HAND || (mode!=Mode.FEED && mode!=Mode.SHEAR))
            return super.use(level,player,hand);
        if (!level.isClientSide()) {
            if (mode==Mode.SHEAR) say(player,"把剪板器放在背包里，主手拿要剪的钢板，右键空气。");
            else ShearMenu.open(player,held);
        }
        return net.minecraft.world.InteractionResultHolder.sidedSuccess(held,level.isClientSide());
    }
    MillTool(Mode mode) {
        super(new Properties().stacksTo(mode == Mode.FEED ? 64 : 1));
        this.mode = mode;
    }
    static void say(Player player, String format, Object... args) {
        player.displayClientMessage(Component.literal("§6[工业原理] §f" + String.format(Locale.ROOT,format,args)),false);
    }
    @Override public InteractionResult useOn(UseOnContext ctx) {
        Player player = ctx.getPlayer();
        BlockPos p = ctx.getClickedPos();
        BlockState state = ctx.getLevel().getBlockState(p);
        boolean plan=mode==Mode.CVT_PLAN || mode==Mode.TANDEM_PLAN || mode==Mode.BUILD || mode==Mode.ROTARY_PLAN;
        boolean optical=state.getBlock() instanceof OpticalBlock;
        if (mode==Mode.SHEAR || player==null || optical && mode!=Mode.INSPECT
                || !plan && !optical && !(state.getBlock() instanceof MachineBlock)) return InteractionResult.PASS;
        if (!(ctx.getLevel() instanceof ServerLevel level)) return InteractionResult.SUCCESS;
        if (!player.isCreative()) {
            say(player,"试玩工具仅供创造模式使用。");
        } else if (mode==Mode.CVT_PLAN) {
            if (ctx.getClickedFace()==Direction.UP) cvtBench(level,p.above(),player);
            else say(player,"请右键平地的上表面，东西方向预留三格。");
        } else if (mode==Mode.TANDEM_PLAN) {
            if (ctx.getClickedFace()==Direction.UP) TandemPlan.build(level,p.above(),player,player.isShiftKeyDown());
            else say(player,"请右键平地的上表面，预留 %d × 7 × 4 格空气。",player.isShiftKeyDown()?7:6);
        } else if (plan) {
            if (ctx.getClickedFace() == Direction.UP) build(level,p.above(),player,mode==Mode.ROTARY_PLAN);
            else say(player,"请右键平地的上表面，预留 5 × 3 × 2 格空气。");
        } else if (optical) {
            optical(level,p,player,state);
        } else {
            Workshop w = of(level).at(p);
            w.commit();
            Nip nip = find(w,p,ctx.getClickLocation());
            if (mode == Mode.INSPECT) inspect(level,p,player,state,w,nip);
            else if (state.getBlock() instanceof MachineBlock b && b.type.cutter()) CutterMenu.interact(level,p,player,b.type,ctx.getItemInHand());
            else if (state.getBlock() instanceof MachineBlock b && b.type.horizontalFeed()) Conveyor.use(level,w,pos(p),player,ctx.getItemInHand());
            else if (nip == null) say(player,"请点两根平行轧辊中的任意一根。辊轴须同向，部件须在同一区块。");
            else if (player.isShiftKeyDown()) MillOutput.take(level,w,nip,player);
            else feed(level,player,w,nip,ctx.getItemInHand());
        }
        return InteractionResult.CONSUME;
    }
    /** 扳手右键读取光学构件；潜行右键切换可调档位或反射镜/分光器的转向面。 */
    private static void optical(ServerLevel level, BlockPos p, Player player, BlockState state) {
        OpticalBlock block=(OpticalBlock)state.getBlock();
        if (player.isShiftKeyDown()) {
            BlockState next;
            if (block.type.usesTurn()) {
                Direction facing=state.getValue(OpticalBlock.FACING);
                Direction current=state.getValue(OpticalBlock.TURN);
                Direction nextTurn=current;
                Direction[] directions=Direction.values();
                for (int i=1;i<=directions.length;i++) {
                    Direction candidate=directions[(current.ordinal()+i)%directions.length];
                    if (candidate.getAxis()!=facing.getAxis()) { nextTurn=candidate; break; }
                }
                next=state.setValue(OpticalBlock.TURN,nextTurn);
            } else {
                next=state.setValue(OpticalBlock.SETTING,(state.getValue(OpticalBlock.SETTING)+1)%3);
            }
            if (level.setBlockAndUpdate(p,next)) {
                OpticalData.of(level).sync(level,p,next);
                if (block.type.usesTurn()) say(player,"转向面 → %s",next.getValue(OpticalBlock.TURN));
                else say(player,"%s",block.type.settingName(next.getValue(OpticalBlock.SETTING)));
            }
            return;
        }
        OpticalData.report(level,p,player);
    }

    static boolean feed(ServerLevel level, Player player, Workshop w, Nip nip, ItemStack stack) {
        var inv=player.getInventory();
        int slot=0;
        while (slot<inv.getContainerSize() && inv.getItem(slot)!=stack) slot++;
        if (slot==inv.getContainerSize()) return false;
        MillControl c=of(level).control(nip);
        if (w.holdCause(nip.anchor())!=null) say(player,"%s",ChunkSafety.reason(level,w.holdCause(nip.anchor())));
        else if (c.mode!=MillControl.Mode.RUN) say(player,"轧机已停机或正在收尾，请先在控制台启动。");
        else if (!nip.a().supported() || !nip.b().supported()) say(player,"轧机缺少支撑，请检查两端的轴承和机架。");
        else if (!w.powered(nip.a().start()) || !w.powered(nip.b().start())) say(player,"传动中断，请检查动力源、齿轮和轴承。");
        else if (c.sign(w,nip)==0) say(player,"两根轧辊旋向不匹配，请检查齿轮啮合。");
        else if (c.pending(w,nip)!=null) say(player,"出口被挡，请清理出口或在面板中取出钢板。");
        else if (Steel.gauge(stack)==0) say(player,"无法识别钢板规格。");
        else if (Steel.gauge(stack)<=Math.round(w.gapM(Lane.of(nip)).orElseThrow()*10000)) say(player,"辊隙必须小于来料厚度。");
        else if (MillIntake.accept(w,nip,c,stack,false)) {
            // Replace the inventory entry: vanilla creative use restores the original object's count.
            inv.setItem(slot,stack.copyWithCount(stack.getCount()-1));
            inv.setChanged();
            of(level).setDirty();
            say(player,"已送料，成品会自动掉出。空手右键看面板，潜行右键可退料。");
            return true;
        } else say(player,"工位被占用。用扳手检查，或潜行空手右键退料。");
        return false;
    }
    static boolean contains(RollAssembly r, Pos p) {
        int d = p.coordinate(r.axis()) - r.start().coordinate(r.axis());
        return d >= 0 && d < r.length() && r.start().offset(r.axis(),d).equals(p);
    }
    static boolean touches(Nip n,BlockPos p) {
        return contains(n.a(),pos(p)) || contains(n.b(),pos(p));
    }
    // Choose the gap nearest the hit: the two halves of a shared roll are distinct targets.
    static Nip find(Workshop w, BlockPos p, Vec3 hit) {
        Nip best=null;
        double nearest=Double.POSITIVE_INFINITY;
        for (Nip n:w.nips()) {
            if (!touches(n,p)) continue;
            double point=switch(n.normal()) { case X -> hit.x; case Y -> hit.y; case Z -> hit.z; };
            double distance=Math.abs(point-(n.anchor().coordinate(n.normal())+1.0));
            if (distance<nearest) { best=n; nearest=distance; }
        }
        return best;
    }
    static String title(Workshop w,Nip n) {
        if (n.normal()==Axis.Y) {
            boolean below=false, above=false;
            for (Nip other:w.nips()) if (other.normal()==Axis.Y) {
                below |= other.b().equals(n.a());
                above |= other.a().equals(n.b());
            }
            if (below || above) return below && above ? "轧机 · 中道" : below ? "轧机 · 上道" : "轧机 · 下道";
        }
        return n.feedAxis()==Axis.Y ? "轧机 · 竖向送料" : "轧机控制台";
    }
    private static void cvtBench(ServerLevel level,BlockPos center,Player player) {
        var chunk=new ChunkPos(center);
        BlockPos base=new BlockPos(Math.clamp(center.getX(),chunk.getMinBlockX()+1,chunk.getMaxBlockX()-1),center.getY(),center.getZ());
        for (int i=-1;i<=1;i++) {
            var at=base.east(i);
            if (!level.isInWorldBounds(at) || !level.hasChunkAt(at) || !level.mayInteract(player,at)
                    || !level.isEmptyBlock(at) || !level.isUnobstructed(null,net.minecraft.world.phys.shapes.Shapes.create(new AABB(at)))) {
                say(player,"试车台需要东西三格空地，检查 %s。",at.toShortString()); return;
            }
        }
        boolean load=player.isShiftKeyDown();
        ComponentType[] line={MOTOR,load ? FLYWHEEL : CVT,load ? LOAD_BENCH : FLYWHEEL};
        for (int i=0;i<line.length;i++) if (!level.setBlockAndUpdate(base.east(i-1),line[i].block.get().defaultBlockState())) {
            say(player,"搭建被阻止，请检查 %s。",base.east(i-1).toShortString()); return;
        }
        if (load) say(player,"负载台 · 空手点东侧制动器切换 0 / 20 / 60 kN·m，潜行点它查性能。");
        else say(player,"试车台已建好 · 空手右键中间的变速箱，试试 4/3，再看东侧飞轮。");
    }
    private static void inspect(ServerLevel level, BlockPos p, Player player, BlockState state, Workshop w, Nip n) {
        MachineBlock b = (MachineBlock)state.getBlock();
        Pos cause=w.holdCause(pos(p));
        if (cause!=null) say(player,"%s",ChunkSafety.reason(level,cause));
        if (player.isShiftKeyDown() && b.type==MECHANICAL_SHEAR) {
            Lane lane=Conveyor.lane(w,pos(p));
            int next=switch (w.cutLengthMm(lane)) { case 500 -> 1000; case 1000 -> 250; default -> 500; };
            if (!w.setCutLengthMm(lane,next)) say(player,"有料时不能改定尺，潜行空手右键取回剩余钢板。");
            else { of(level).setDirty(); say(player,"剪板定尺 → %d mm · 短余料从下方排出。",next); }
            return;
        }
        if (player.isShiftKeyDown() && b.type == MOTOR) {
            BlockState next = state.cycle(MachineBlock.POWER);
            if (level.setBlockAndUpdate(p,next)) {
                of(level).place(p,b.part(next));
                say(player,"启动扭矩 → %d N·m",(int)b.part(next).maxTorque());
            }
            return;
        }
        if (player.isShiftKeyDown() && n != null) {
            Lane lane = Lane.of(n);
            double gap = w.gapM(lane).orElseThrow() > .015 ? .010 : .020;
            if (of(level).control(n).pending(w,n) == null && w.setGapM(lane,gap)) { of(level).setDirty(); say(player,"工作辊隙 → %.0f mm",gap*1000); }
            else say(player,"有料时禁止调隙，请先退料。");
            return;
        }
        double omega = w.speed(pos(p));
        if (b.type==CVT) {
            var box=w.partsView().get(pos(p)).cvt();
            say(player,"无级变速箱 · %.6f× → %.6f×%s · 黄入 %+.2f → 青出 %+.2f RPM",
                    box.ratio(),box.target(),box.locked()?" 目标已锁":"",omega*30/Math.PI,omega*box.ratio()*30/Math.PI);
        }
        if (b.type==DRIVE_BELT) {
            say(player,"动力皮带 · 带速 %.3f m/s · 仅传递动力，不运料",Math.abs(omega)*b.part(state).radius());
            return;
        }
        if (b.type.pulley()) say(player,"带轮 Ø%.0f mm · 轮缘 %.3f m/s · 已接 %d 侧",
                b.part(state).radius()*2000,Math.abs(omega)*b.part(state).radius(),Integer.bitCount(b.part(state).beltLinks()));
        say(player,"%s 轴  |  %+.2f rad/s  ·  %+.1f RPM  |  %s  |  本区块待领 %d 件",
                state.getValue(MachineBlock.AXIS),omega,omega*30/Math.PI,w.locked(pos(p))?"§c锁死§f":"未锁定",w.pendingOutputs().size());
        w.rating(pos(p)).ifPresent(r->{
            say(player,"%s %.1f RPM · 已用 %.0f%% · 限速件 %s",r.governed()?"§c限速中§f":r.speedFraction()>=.8?"接近上限":"整链上限",
                    r.maxOmega()*30/Math.PI,r.speedFraction()*100,block(r.limitingPart()).toShortString());
            if (r.loadFraction()>=.8) say(player,"%s · 整链启动需求 %.0f%%，建议减速增扭或分道次。",r.loadFraction()>=1?"§c过载§f":"高负载",100*r.loadFraction());
        });
        if (b.type == MOTOR) say(player,"启动扭矩 %d N·m。潜行右键切换 40,000 → 10,000 → 60,000。",(int)b.part(state).maxTorque());
        if (b.type==SHEAR_FEED) {
            Lane lane=Conveyor.lane(w,pos(p));
            var reading=w.read(lane).orElseThrow();
            say(player,"%s · 每转一刀 · 空手开面板，潜行取料",Conveyor.rotaryStatus(w,lane));
            int sign=w.batchDirection(lane);
            if (sign==0) sign=Conveyor.sign(w,lane);
            say(player,"%s · %s",sign==0?"检查动力及传动比":"出口 "+block(w.port(lane,sign).pos()).toShortString(),
                    reading.piece().map(Steel::from).map(Steel::dimensions).orElse("空仓"));
            if (reading.state()==Workshop.State.OUTPUT_BLOCKED) say(player,"出口受阻，检查前方或下游。");
            return;
        }
        if (b.type==MECHANICAL_SHEAR) {
            Lane lane=Conveyor.lane(w,pos(p));
            int sign=Conveyor.sign(w,lane);
            var reading=w.read(lane).orElseThrow();
            say(player,"定尺 %d mm · 刀具上限 20 mm · 空仓潜行右键换档 · 空手开面板，潜行取料",w.cutLengthMm(lane));
            say(player,"%s · 下方留空排余料 · %s",sign==0?"无动力":"出口 "+block(w.port(lane,sign).pos()).toShortString(),
                    reading.piece().map(Steel::from).map(Steel::dimensions).orElse("空仓"));
            if (reading.state()==Workshop.State.OUTPUT_BLOCKED) say(player,"请检查前方出料口、下游动力以及下方余料口。");
            return;
        }
        if (b.type == BELT) {
            Lane belt=Conveyor.lane(w,pos(p));
            int sign=w.batchDirection(belt);
            if (sign==0) sign=Conveyor.sign(w,belt);
            var d=w.diagnose(belt).orElseThrow();
            say(player,"带速 %.2f m/s · %s · %s",Math.abs(omega)*b.part(state).radius(),
                    sign==0?"无动力":"出口 "+block(w.port(belt,sign).pos()).toShortString(),
                    d.reading().state()==Workshop.State.OUTPUT_BLOCKED?Conveyor.blockage(level,w,belt,sign,d.reading()):d.action());
        }
        if (b.type.roll() && n == null) say(player,"未找到配对辊，请检查轴向、平行位置和区块边界。");
        if (n == null) return;
        var control=of(level).control(n);
        Lane lane=Lane.of(n);
        Diagnosis d = w.diagnose(lane).orElseThrow();
        int sign=d.reading().piece().isPresent() || control.pending(w,n)!=null ? control.batchSign(n) : control.sign(w,n);
        if (sign==0) say(player,"%s · 无有效送料方向，请检查动力和齿轮旋向。",title(w,n));
        else say(player,"%s  ·  入口 %s  ·  出口 %s",title(w,n),
                block(w.port(lane,-sign).pos()).toShortString(),block(w.port(lane,sign).pos()).toShortString());
        say(player,"辊隙 %.1f mm  ·  进度 %.0f%%  |  %s",1000*d.gapM(),100*d.reading().progress(),d.action());
        w.strip(lane).ifPresent(s -> say(player,"%d 架连轧 · 第 %d→%d 架线速比 %.4f → %.4f · 本跨已咬入 %.1f mm · 在上游 %s 取回",
                s.stands(),s.pair(),s.pair()+1,s.actualRatio(),s.targetRatio(),1000*s.consumedM(),block(s.owner().pos()).toShortString()));
        if (!d.missingSupports().isEmpty()) say(player,"缺少支撑：%s",d.missingSupports().stream().map(q -> block(q).toShortString()).toList());
        if (d.reading().state() == Workshop.State.STALLED) {
            var a = d.shafts().getFirst();
            int shaftSign=control.reverse ? -d.expectedFirstSign() : d.expectedFirstSign();
            say(player,"首轴可用 %.2f  /  需求 %.2f  /  缺口 %.2f N·m",shaftSign*a.signedStartingTorque(),a.requiredTorque(),a.deficit(shaftSign));
        }
        d.blockedOutlet().ifPresent(l -> say(player,"检查出口：%s",block(l.pos()).toShortString()));
    }

    static void collect(ServerLevel level, BlockPos p, Player player, Vec3 hit) {
        if (!player.isCreative()) return;
        Workshop w = of(level).at(p);
        w.commit();
        if (level.getBlockState(p).getBlock() instanceof MachineBlock b && b.type.horizontalFeed()) {
            Conveyor.use(level,w,pos(p),player,ItemStack.EMPTY);
            return;
        }
        Nip n = find(w,p,hit);
        if (n == null) {
            say(player,"请空手右键成对的轧辊打开面板。拆机退料会自动掉出。");
            return;
        }
        MillOutput.take(level,w,n,player);
    }

    private static void build(ServerLevel level, BlockPos target, Player player, boolean rotary) {
        ChunkPos chunk = new ChunkPos(target);
        BlockPos root = new BlockPos(Math.clamp(target.getX(),chunk.getMinBlockX()+3,chunk.getMaxBlockX()-1),
                target.getY(),Math.clamp(target.getZ(),chunk.getMinBlockZ()+1,chunk.getMaxBlockZ()-1));
        Map<BlockPos, ComponentType> plan = new LinkedHashMap<>();
        for (int y=0; y<2; y++) {
            BlockPos row = root.above(y);
            plan.put(row,rotary ? (y==0 ? SHEAR_FEED : KNIFE_ROTOR) : ROLL);
            for (int x : new int[]{-1,1}) {
                plan.put(row.offset(x,0,0),BEARING);
                plan.put(row.offset(x,0,-1),FRAME);
            }
            plan.put(row.west(2),GEAR_40);
        }
        plan.put(root.west(3),MOTOR);
        for (int x=-3; x<=1; x++) for (int y=0; y<=1; y++) for (int z=-1; z<=1; z++) {
            BlockPos q = root.offset(x,y,z);
            if (!level.isInWorldBounds(q) || !level.mayInteract(player,q) || !level.isEmptyBlock(q)
                    || (plan.containsKey(q) && !level.isUnobstructed(null,net.minecraft.world.phys.shapes.Shapes.create(new AABB(q))))) {
                say(player,"需要 5 × 3 × 2 格空地，请避开玩家和障碍。检查：%s",q.toShortString());
                return;
            }
        }
        for (var e : plan.entrySet()) {
            if (!level.setBlockAndUpdate(e.getKey(),e.getValue().block.get().defaultBlockState().setValue(MachineBlock.AXIS,Direction.Axis.X))) {
                say(player,"放置被阻止，未完成搭建。请检查 %s。",e.getKey().toShortString()); return;
            }
        }
        Item[] tools=rotary ? new Item[]{Principia.PLATE.get(),Principia.WRENCH.get(),FINE_GEAR_60.block.get().asItem(),FINE_GEAR_30.block.get().asItem()}
                : new Item[]{Principia.BILLET.get(),Principia.WRENCH.get(),Principia.SHEAR.get()};
        for (var tool : tools) {
            ItemStack stack = new ItemStack(tool);
            if (!player.getInventory().contains(stack) && player.getInventory().getFreeSlot() >= 0) player.getInventory().add(stack.copyWithCount(tool==Principia.BILLET.get() ? 8 : tool==Principia.PLATE.get() ? 2 : 1));
        }
        if (rotary) say(player,"旋剪已搭好。空手右键开面板，持板右键送料 · 北进南出。空仓后换细齿轮：下 60 上 30，500 → 250 mm。");
        else say(player,"轧机已搭好。空手右键银色辊打开面板，热钢坯右键送料，钢板自动掉出。手持图纸右键空气领取指南。");
    }
}
