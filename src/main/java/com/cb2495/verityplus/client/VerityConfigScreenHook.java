package com.cb2495.verityplus.client;

import com.cb2495.verityplus.client.config.VerityConfigScreenFactory;
import com.cb2495.verityplus.client.config.VerityPlusConfigScreen;
import com.cb2495.verityplus.config.VeritySpec;
import com.cb2495.verityplus.util.Log;
import com.cb2495.verityplus.VerityPlus;

import net.minecraft.client.gui.screens.Screen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.forgespi.language.IModInfo;
import net.minecraftforge.fml.ModContainer;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/**
 * 接管 Verity 在「§Mods」列表里的 Config 按钮。
 *
 * <p><b>关键：扩展点要挂到 Verity 自己的 ModContainer 上，不是我们的。</b>
 *
 * <p>Forge 的「Mods → Config」按钮是这样找界面的（{@code ModListScreen.displayModConfig}）：
 * <pre>{@code
 * ConfigScreenHandler.getScreenFactoryFor(选中的 mod 的 IModInfo)
 * }</pre>
 * 而 {@code getScreenFactoryFor} 内部是：
 * <pre>{@code
 * ModList.get().getModContainerById(modInfo.getModId())
 *        .flatMap(container -> container.getCustomExtension(ConfigScreenFactory.class))
 * }</pre>
 * 也就是说，<b>它按「哪个 mod 被选中」去查那个 mod 的容器</b>。
 * 选中 Verity 时 {@code modId} 是 {@code "verity"}，只会查到 Verity 容器上的扩展点。
 *
 * <h3>两个容器要各注册一份</h3>
 * {@code ModLoadingContext.registerExtensionPoint} 写的是 {@code getContainer()}，
 * 也就是<b>我们自己的</b>容器。早先只给 Verity 注册了工厂，于是出现一个尴尬的对称错误：
 * <b>点 Verity 能打开中文配置，点 VerityPlus 却什么都打不开</b>（按钮是灰的）。
 * 玩家会去点自己模组那一行的 Config，所以两份都得有：
 * <ul>
 *   <li>Verity 容器上的那份 → {@link #install()}</li>
 *   <li>自己容器上的那份   → {@link #installOwn()}</li>
 * </ul>
 *
 * <p><b>覆盖 Verity 那一份：</b>用 {@link ModList#getModContainerById} 拿到 Verity 的
 * {@link ModContainer}，直接调它的 {@code registerExtensionPoint}。那个方法内部就是一个
 * {@code Map.put}，没有「已存在则拒绝」的检查，所以能覆盖 Verity 先前注册的那一份。
 *
 * <p>注册时机放在 {@code FMLClientSetupEvent}，且用 {@code LOWEST} 优先级排在最后执行，
 * 这样正常情况下我们写在 Verity 之后，赢下来。但优先级排序不能当作唯一保证——
 * 所以另外补了一道保险（{@link ScreenGuard}）：每次 Mods 列表界面初始化时
 * 无条件再挂一遍，点 Config 按钮时一定是我们这一份。
 */
@Mod.EventBusSubscriber(modid = VerityPlus.MODID, value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.MOD)
public final class VerityConfigScreenHook {

    private VerityConfigScreenHook() {}

    /** Verity 的 modId。 */
    private static final String VERITY_MOD_ID = "verity";

    /** 是否已经接管过，避免重复注册与重复日志。 */
    private static boolean hooked;

    /** 本模组自己的配置界面是否已注册。 */
    private static boolean ownHooked;

    /**
     * 在客户端初始化阶段把中文界面挂到 Verity 的容器上，同时给本模组自己
     * 注册一份配置界面。
     *
     * <p>用 {@code LOWEST}：Mod 总线上 Verity 的 {@code onClientSetup} 是默认优先级，
     * 我们排到最后执行，确保它写完之后我们再覆盖。
     */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void onClientSetup(FMLClientSetupEvent event) {
        install();
        installOwn();
    }

    /**
     * 给<b>本模组自己</b>注册配置界面工厂。
     *
     * <h3>为什么必须单独注册</h3>
     * Forge 的「Mods → Config」按钮按<b>被选中的那个 mod</b> 去查它容器上的
     * {@code ConfigScreenFactory} 扩展点（见类注释）。{@link #install()} 只挂到了
     * Verity 的容器上，所以玩家点 VerityPlus 那一行的 Config 按钮时查不到任何工厂，
     * 按钮是灰的、点不动。
     * <p>两个容器要各注册一份：Verity 那份负责「点 Verity 打开中文配置」，
     * 这一份负责「点 VerityPlus 打开本模组自己的开关」。
     *
     * <h3>为什么用 {@code getContainer()} 而不是按 modId 查</h3>
     * 这次要的正是「我们自己的」容器。{@code ModLoadingContext.get()} 在
     * {@code FMLClientSetupEvent} 阶段仍然可用，指向的也是本模组的容器。
     */
    public static void installOwn() {
        if (ownHooked) return;
        try {
            ModContainer self = ModList.get().getModContainerById(VerityPlus.MODID).orElse(null);
            if (self == null) {
                Log.warn("找不到自己的 ModContainer，VerityPlus 的配置按钮将不可用");
                return;
            }
            self.registerExtensionPoint(
                    ConfigScreenHandler.ConfigScreenFactory.class,
                    () -> new ConfigScreenHandler.ConfigScreenFactory(
                            (minecraft, previous) -> ownScreen(previous)));
            ownHooked = true;
            Log.info("已注册本模组的配置界面");
        } catch (RuntimeException | LinkageError e) {
            Log.warn("注册本模组配置界面失败: " + e);
        }
    }

    /**
     * 构建本模组自己的配置界面。
     * <p>建不出来时返回 {@code null}——Forge 对 {@code null} 的处理是原地不动，
     * 玩家关掉界面即可，不会卡住。
     */
    private static Screen ownScreen(Screen previous) {
        return VerityPlusConfigScreen.create(previous);
    }

    /**
     * 把中文界面的工厂挂到 Verity 的 ModContainer 上。
     *
     * @return 是否挂成功
     */
    public static boolean install() {
        if (hooked) return true;
        try {
            if (!ModList.get().isLoaded(VERITY_MOD_ID)) return false;
            // Verity 装了但配置还读不到（配置类改了或者还没初始化）：不接管
            if (VeritySpec.spec() == null) {
                Log.info("Verity 已加载但读不到它的配置，保留原配置界面");
                return false;
            }
            var container = ModList.get().getModContainerById(VERITY_MOD_ID).orElse(null);
            if (container == null) {
                Log.warn("找不到 Verity 的 ModContainer，保留原配置界面");
                return false;
            }
            container.registerExtensionPoint(
                    ConfigScreenHandler.ConfigScreenFactory.class,
                    () -> new ConfigScreenHandler.ConfigScreenFactory(
                            (minecraft, previous) -> screen(previous)));
            hooked = true;
            Log.info("已接管 Verity 的配置界面，将显示中文版");
            return true;
        } catch (RuntimeException | LinkageError e) {
            Log.warn("接管 Verity 配置界面失败，保留原界面: " + e);
            return false;
        }
    }

    /**
     * 构建中文界面。
     * <p>单独包一层是为了在中文界面建不出来时退回 Verity 自己的界面，
     * 而不是把玩家扔回主菜单：{@link VerityConfigScreenFactory#create} 返回
     * {@code null} 表示「建不出来」。
     */
    private static Screen screen(Screen previous) {
        Screen chinese = VerityConfigScreenFactory.create(previous);
        return chinese != null ? chinese : VerityConfigScreenFactory.originalScreen(previous);
    }

    /**
     * 保险：万一 Verity 的注册晚于我们（把我们的覆盖掉了），这里再补一次。
     *
     * <p>钩在「Mods 列表界面打开」这一刻：玩家要点 Config 按钮，必须先有这个界面，
     * 而界面初始化早于任何按钮点击。所以只要在这里补装，点下去时一定是我们的工厂。
     *
     * <p>放在 FORGE 总线上（而不是 Mod 总线）：界面事件只在游戏运行时发生。
     */
    @Mod.EventBusSubscriber(modid = VerityPlus.MODID, value = Dist.CLIENT,
            bus = Mod.EventBusSubscriber.Bus.FORGE)
    public static final class ScreenGuard {

        private ScreenGuard() {}

        @SubscribeEvent
        public static void onScreenInit(net.minecraftforge.client.event.ScreenEvent.Init.Post event) {
            // Mods 列表每次打开都补一次：那个 Map 写入只是 put，重复写同一个工厂无副作用
            if (event.getScreen() instanceof net.minecraftforge.client.gui.ModListScreen) {
                reinstallIfNeeded();
                pinVerityPlusUnderVerity(event.getScreen());
            }
        }
    }

    /**
     * 无条件把中文界面工厂再挂一遍。
     *
     * <p>和 {@link #install()} 的区别：这里不看 {@code hooked}，
     * 因为要救的正是「我们装过、但被 Verity 后注册覆盖掉」的情况。
     */
    public static void reinstallIfNeeded() {
        if (!ModList.get().isLoaded(VERITY_MOD_ID)) return;
        if (VeritySpec.spec() == null) return;
        try {
            var container = ModList.get().getModContainerById(VERITY_MOD_ID).orElse(null);
            if (container == null) return;
            container.registerExtensionPoint(
                    ConfigScreenHandler.ConfigScreenFactory.class,
                    () -> new ConfigScreenHandler.ConfigScreenFactory(
                            (minecraft, previous) -> screen(previous)));
        } catch (RuntimeException | LinkageError e) {
            Log.warn("重新接管 Verity 配置界面失败: " + e);
        }
    }

    /**
     * 让 Forge Mods 列表的「默认排序」里 Verity Plus 紧跟在 Verity 后面。
     *
     * <p>Forge 的默认排序（{@code SortType.NORMAL}）不按名字排，而是保持 FML
     * 拓扑排序后的原顺序；只靠 {@code mods.toml} 的 {@code ordering = "AFTER"}
     * 只能保证本模组在 Verity 之后加载，中间仍会夹着与两者无关的模组。
     * 这里在 Mods 界面初始化完成后，把界面自己保存的 {@code mods} 与
     * {@code unsortedMods} 两份列表都调整一下——只动默认顺序，玩家点
     * A-Z / Z-A 仍由 Forge 按名字重排。搜索时 Forge 会基于 {@code unsortedMods}
     * 重新筛选，所以那份也要一起调整，否则输入一次搜索就回到原顺序。
     *
     * <p>字段来自 Forge 47.x 的 {@code ModListScreen}；取不到或没有同时装两个
     * 模组时静默放弃，不影响 Mods 界面正常使用。
     */
    private static void pinVerityPlusUnderVerity(Screen screen) {
        try {
            Field modsField = screen.getClass().getDeclaredField("mods");
            Field unsortedField = screen.getClass().getDeclaredField("unsortedMods");
            modsField.setAccessible(true);
            unsortedField.setAccessible(true);
            List<IModInfo> mods = castInfos(modsField.get(screen));
            List<IModInfo> unsorted = castInfos(unsortedField.get(screen));
            List<IModInfo> pinnedMods = pinOrder(mods);
            List<IModInfo> pinnedUnsorted = pinOrder(unsorted);
            if (pinnedMods != null) modsField.set(screen, pinnedMods);
            if (pinnedUnsorted != null) unsortedField.set(screen, pinnedUnsorted);
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.warn("调整 Forge Mods 列表顺序失败（不影响使用）: " + e);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<IModInfo> castInfos(Object value) {
        return (List<IModInfo>) value;
    }

    /**
     * 把 Verity Plus 移到 Verity 后面一位；已经相邻或缺少任一者时返回 {@code null}，
     * 表示不需要改动。
     */
    private static List<IModInfo> pinOrder(List<IModInfo> source) {
        int verityAt = -1;
        int plusAt = -1;
        for (int i = 0; i < source.size(); i++) {
            String id = source.get(i).getModId();
            if ("verity".equals(id)) {
                verityAt = i;
            } else if (VerityPlus.MODID.equals(id)) {
                plusAt = i;
            }
        }
        if (verityAt < 0 || plusAt < 0 || plusAt == verityAt + 1) return null;

        List<IModInfo> result = new ArrayList<>(source);
        IModInfo plus = result.remove(plusAt);
        int target = -1;
        for (int i = 0; i < result.size(); i++) {
            if ("verity".equals(result.get(i).getModId())) {
                target = i;
                break;
            }
        }
        if (target < 0) return null;
        result.add(target + 1, plus);
        return result;
    }
}
