package com.cb2495.verityplus.prompt;

import net.minecraftforge.fml.ModList;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * 启动自检：确认 mixin 依赖的那些「外部名字」还在不在。
 *
 * <h3>这个类解决什么问题</h3>
 * 本模组的三个 mixin 各自依赖一个来自 Verity 或 Minecraft 的名字：
 * <table border="1">
 *   <caption>依赖清单</caption>
 *   <tr><th>mixin</th><th>依赖的名字</th><th>谁改名就会失效</th></tr>
 *   <tr><td>{@code AiManagerTtsMixin}</td>
 *       <td>{@code AiManager.lambda$queryAI$7}</td>
 *       <td><b>Verity</b> 改一行代码</td></tr>
 *   <tr><td>{@code PlayerListChatMixin}</td>
 *       <td>{@code PlayerList.m_240416_}</td>
 *       <td>Minecraft 版本</td></tr>
 *   <tr><td>{@code AiApiPromptMixin}</td>
 *       <td>{@code AiAPI.getSystemPrompt} 等</td>
 *       <td><b>Verity</b> 改方法名或参数</td></tr>
 *   <tr><td>{@code AudioHudTextMixin}</td>
 *       <td>{@code AudioHudRenderer.onRenderOverlay}，以及它体内
 *           {@code GuiGraphics.m_280056_} 两处、{@code Font.m_92895_} 一处</td>
 *       <td><b>Verity</b> 改渲染逻辑 / <b>Minecraft</b> 改 SRG 名</td></tr>
 * </table>
 * <p>{@code AudioHudTextMixin} 这一项<b>查不到</b>「方法体内的调用点还在不在」——
 * 反射只能看到方法本身。它那三条注入都写了 {@code require = 0}，
 * 名字对不上时只会静默失效，表现是录音时左下角仍是英文。所以这里只查
 * {@code onRenderOverlay} 存在与否，调用点那层靠 {@link #checkAudioHud} 的说明。
 *
 * <h3>为什么必须主动检查</h3>
 * 所有 mixin 的 {@code injectors.defaultRequire} 都是 {@code 0}——
 * 这是有意的：注入点对不上时我们要的是「不生效」，而不是「玩家启动崩」。
 * <p>代价是<b>静默</b>。最典型的是 {@code lambda$queryAI$7}：它是编译器给
 * lambda 起的名字，Verity 多写一行代码就可能变成 {@code lambda$queryAI$9}，
 * 于是 TTS 又开始念双语。玩家只会觉得「模组坏了」，很难联想到是名字对不上。
 * <p>所以这里在启动时把名字挨个查一遍，对不上的直接打出警告和排查方法。
 *
 * <h3>为什么放在客户端也调</h3>
 * 单人游戏里客户端和服务端同进程，Verity 的类都在。专用服务端上这个模组
 * 根本不会加载（{@code mods.toml} 是 {@code side = "CLIENT"}），所以只在客户端查就够了。
 */
public final class MixinSelfCheck {

    private MixinSelfCheck() {}

    private static final String TAG = "[VerityPlus][SELFCHECK] ";

    /** 只在第一次调用时查，之后直接返回缓存结果。 */
    private static volatile List<String> problems;

    // ---------- 运行时命中计数 ----------
    //
    // 光查「目标方法在不在」是不够的：注入点写错时（比如把 @ModifyArg 指向
    // 方法自己不调用的东西），目标方法明明存在，注入却永远匹配不上。
    //
    // 这个坑踩过两次——PlayTtsPayload 和 PlayerList 都是同一个误解，
    // 两次都是「日志里没有那一行」才发现。所以这里直接统计每个注入点
    // 有没有被命中，再跟「模型有没有回过话」比一比，就能当场断言：
    //   有对话、却没有命中 -> 注入没生效。

    private static final java.util.concurrent.atomic.AtomicBoolean SEEN_SYSTEM_PROMPT =
            new java.util.concurrent.atomic.AtomicBoolean();
    private static final java.util.concurrent.atomic.AtomicBoolean SEEN_SPEECH =
            new java.util.concurrent.atomic.AtomicBoolean();
    private static final java.util.concurrent.atomic.AtomicBoolean SEEN_DISPLAY =
            new java.util.concurrent.atomic.AtomicBoolean();

    /** 打过一次「注入没生效」的结论就不再重复刷屏。 */
    private static final java.util.concurrent.atomic.AtomicBoolean RUNTIME_REPORTED =
            new java.util.concurrent.atomic.AtomicBoolean();

    /** 三个 mixin 各自调用，标记自己跑过一次。 */
    public static void noteSystemPrompt() {
        SEEN_SYSTEM_PROMPT.set(true);
        reportRuntimeOnce();
    }

    public static void noteSpeech() {
        SEEN_SPEECH.set(true);
        reportRuntimeOnce();
    }

    public static void noteDisplay() {
        SEEN_DISPLAY.set(true);
        reportRuntimeOnce();
    }

    /**
     * 第一次收到 AI 回复之后检查命中情况。
     *
     * <h3>为什么要等「有对话」再判断</h3>
     * 三个注入点都只在模型回复时才触发。刚进游戏没说话时全是「未命中」，
     * 那时报告等于误报。所以只在 {@code getSystemPrompt} 命中过之后才判断——
     * 它和另外两个由同一次对话触发。
     *
     * <h3>为什么允许 {@code speech} 未命中</h3>
     * TTS 那条走 {@code PlayTtsPayload} 的构造，只有真的说话才触发；
     * 而且玩家可能关掉了 TTS。所以它只警告、不当作错误。
     * <p>{@code display} 是聊天栏那条：只要有回复就必然经过广播。
     * 它没命中，基本可以断定注入点写错了。
     */
    private static void reportRuntimeOnce() {
        if (!SEEN_SYSTEM_PROMPT.get()) return;
        // broadcast 的注入处理器已命中时，纯英文或短消息可能不含 |||，不能据此断言没有生效。
        if (SEEN_DISPLAY.get()) return;
        if (!RUNTIME_REPORTED.compareAndSet(false, true)) return;
        // 给同一轮里其它注入点一点时间：它们由同一次回复触发，
        // 但执行顺序上 display 可能晚于 systemPrompt
        Thread watchdog = new Thread(() -> {
            try {
                Thread.sleep(10_000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            if (SEEN_DISPLAY.get()) return;
            System.out.println(TAG + "WARN display hook never fired after an AI reply. "
                    + "Chat hook has not been hit; prefix or chat truncation may be inactive. "
                    + "(speech fired=" + SEEN_SPEECH.get() + "; broadcast with no ||| is valid)");
            System.out.println(TAG + "WARN check the @ModifyVariable target of "
                    + "PlayerListChatMixin; a wrong @At(INVOKE) silently never matches");
        }, "VerityPlus-SelfCheck-Watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
    }

    /** 调试用：一次性把三个注入点的命中情况打出来。 */
    public static void dumpHits() {
        System.out.println(TAG + "hits systemPrompt=" + SEEN_SYSTEM_PROMPT.get()
                + " speech=" + SEEN_SPEECH.get()
                + " display=" + SEEN_DISPLAY.get());
    }

    /**
     * 跑一次自检，把结果打进日志。
     * <p>重复调用只查一次。
     *
     * @return 有问题的项；全部正常时返回空列表
     */
    public static List<String> run() {
        List<String> cached = problems;
        if (cached != null) return cached;

        List<String> found = new ArrayList<>();
        try {
            if (!ModList.get().isLoaded("verity")) {
                // 没有 Verity 就没有需要检查的东西。mods.toml 已声明强制依赖，
                // 正常不会走到这里
                found.add("verity not loaded");
            } else {
                checkAiManager(found);
                checkAiApi(found);
                checkPlayerList(found);
                checkAudioHud(found);
                checkDaylightCycle(found);
                checkSummonGuard(found);
                checkKarmaGuard(found);
                checkDemonTickRecovery(found);
            }
        } catch (Throwable t) {
            // 自检本身绝不能影响启动
            found.add("self-check crashed: " + t);
        }

        if (found.isEmpty()) {
            System.out.println(TAG + "all injection targets found");
        } else {
            for (String problem : found) {
                System.out.println(TAG + "MISSING " + problem);
            }
            System.out.println(TAG + "some injections will silently do nothing; "
                    + "see the class comment of MixinSelfCheck for how to fix");
        }
        problems = List.copyOf(found);
        return problems;
    }

    /**
     * 检查 {@code AiManager.lambda$queryAI$7}。
     * <p>这是最脆弱的一项：lambda 名字由编译器生成。
     * <p>找不到时把现有的 {@code lambda$queryAI$N} 全列出来，
     * 直接告诉用户该改成哪个。
     */
    private static void checkAiManager(List<String> found) {
        try {
            Class<?> clazz = Class.forName("varmite.verity.entity.llm.AiManager",
                    false, MixinSelfCheck.class.getClassLoader());
            boolean hasTarget = false;
            List<String> lambdas = new ArrayList<>();
            for (Method method : clazz.getDeclaredMethods()) {
                String name = method.getName();
                if ("lambda$queryAI$7".equals(name)) {
                    hasTarget = true;
                } else if (name.startsWith("lambda$queryAI$")) {
                    // 只收「参数里带 String」的，那些才是发消息的分支；
                    // 别的 lambda 是取实体、判断条件之类，改了也没用
                    for (Class<?> param : method.getParameterTypes()) {
                        if (param == String.class) {
                            lambdas.add(name);
                            break;
                        }
                    }
                }
            }
            if (!hasTarget) {
                lambdas.sort(String::compareTo);
                found.add("AiManager.lambda$queryAI$7 (TTS split inactive). "
                        + "Candidates taking a String: " + lambdas);
            }
        } catch (Throwable t) {
            found.add("AiManager not found: " + t);
        }
    }

    /**
     * 检查 {@code VerityEntity.m_8119_} 里有没有 {@code doDaylightCycle.set(...)}。
     *
     * <h3>查不了字节码细节，只能查方法在不在</h3>
     * {@code @WrapOperation} 真正匹配的是方法体里那一条
     * {@code invokevirtual GameRules$BooleanValue.m_46246_}。反射看不到方法体，
     * 所以这里退一步：确认 {@code m_8119_} 这个方法存在。
     * <p>方法在、注入点不在的情况，{@code require = 0} 会静默放过，
     * 表现是「昼夜循环还是被 Verity 冻住」。这时去日志搜
     * {@code DAYLIGHT_FREEZE_BLOCKED}——一条都没有就说明没挂上，
     * 用 {@code javap -c} 重新核对那条调用的描述符。
     */
    private static void checkDaylightCycle(List<String> found) {
        try {
            Class<?> clazz = Class.forName("varmite.verity.entity.verity.VerityEntity",
                    false, MixinSelfCheck.class.getClassLoader());
            boolean hasTick = false;
            for (Method method : clazz.getDeclaredMethods()) {
                if ("m_8119_".equals(method.getName()) && method.getParameterCount() == 0) {
                    hasTick = true;
                    break;
                }
            }
            if (!hasTick) {
                found.add("VerityEntity.m_8119_ (daylight-cycle guard inactive). "
                        + "The un-obfuscated name may have changed; "
                        + "check VerityDaylightCycleMixin's @WrapOperation target");
            }
        } catch (Throwable t) {
            found.add("VerityEntity not found: " + t);
        }
    }

    /**
     * 检查 {@code Tools.transform_next_day} 在不在。
     *
     * <p>{@code ToolsSummonGuardMixin} 用它拦路线 2 之后的召唤。
     * 找不到时工具名可能变了，那个 mixin 会静默失效
     * （{@code require = 0}），表现是「路线 2 之后 LLM 还能召唤 demon」。
     * <p>日志里搜 {@code SUMMON_BLOCKED} 可以确认它有没有真的生效。
     */
    private static void checkSummonGuard(List<String> found) {
        try {
            Class<?> clazz = Class.forName("varmite.verity.entity.llm.actions.Tools",
                    false, MixinSelfCheck.class.getClassLoader());
            boolean foundMethod = false;
            for (Method method : clazz.getDeclaredMethods()) {
                if ("transform_next_day".equals(method.getName())
                        && method.getParameterCount() == 0) {
                    foundMethod = true;
                    break;
                }
            }
            if (!foundMethod) {
                found.add("Tools.transform_next_day (summon guard inactive). "
                        + "Check ToolsSummonGuardMixin's @ModifyReturnValue method name");
            }
        } catch (Throwable t) {
            found.add("Tools not found: " + t);
        }
    }

    /**
     * 核对原版扣好感所用方法的存在性与参数，避免参数截留 Mixin 静默失效。
     * 具体调用点由编译后的 ASM 探针确认。
     */
    private static void checkKarmaGuard(List<String> found) {
        try {
            Class<?> target = Class.forName("varmite.verity.event.ModEvents",
                    false, MixinSelfCheck.class.getClassLoader());
            boolean foundMethod = false;
            for (Method method : target.getDeclaredMethods()) {
                if ("setAndSyncKarma".equals(method.getName()) && method.getParameterCount() == 2
                        && method.getReturnType() == void.class) {
                    foundMethod = true;
                    break;
                }
            }
            if (!foundMethod) {
                found.add("ModEvents.setAndSyncKarma (Fight ending karma guard inactive)");
            }
        } catch (Throwable t) {
            found.add("ModEvents not found: " + t);
        }
    }

    /** 检查用于补结算 demon 的每个世界实体 tick 回调确实存在。 */
    private static void checkDemonTickRecovery(List<String> found) {
        try {
            Class<?> clazz = Class.forName("net.minecraft.server.level.ServerLevel",
                    false, MixinSelfCheck.class.getClassLoader());
            boolean hasTick = false;
            for (Method method : clazz.getDeclaredMethods()) {
                if ("m_8647_".equals(method.getName()) && method.getParameterCount() == 1
                        && method.getReturnType() == void.class) { hasTick = true; break; }
            }
            if (!hasTick) found.add("ServerLevel.m_8647_ (demon disappearance fallback inactive)");
        } catch (Throwable t) {
            found.add("ServerLevel tickNonPassenger not found: " + t);
        }
    }

    /**
     * 检查 {@code AiAPI} 的两个注入目标。
     * <p>按参数个数 + 返回类型找，不按精确描述符——
     * 精确描述符里带 Minecraft 的类，这里用 {@code Class.forName} 逐个解析太脆，
     * 而且方法名本身已经足够定位。真要到了「方法名不对」的程度，
     * 描述符对不对也已经无所谓了。
     */
    private static void checkAiApi(List<String> found) {
        try {
            Class<?> clazz = Class.forName("varmite.verity.entity.llm.AiAPI",
                    false, MixinSelfCheck.class.getClassLoader());
            boolean hasSystemPrompt = false;
            boolean hasAsk = false;
            boolean hasInlineTags = false;
            for (Method method : clazz.getDeclaredMethods()) {
                String name = method.getName();
                Class<?>[] params = method.getParameterTypes();
                if ("getSystemPrompt".equals(name) && params.length == 4
                        && method.getReturnType() == String.class) {
                    hasSystemPrompt = true;
                } else if ("ask".equals(name) && params.length == 7
                        && method.getReturnType() == String.class) {
                    hasAsk = true;
                } else if ("processInlineTags".equals(name) && params.length == 4
                        && method.getReturnType() == String.class) {
                    hasInlineTags = true;
                }
            }
            if (!hasSystemPrompt) {
                found.add("AiAPI.getSystemPrompt (prompt observer + prompt length broken)");
            }
            if (!hasAsk) {
                found.add("AiAPI.ask (player/world context capture broken)");
            }
            if (!hasInlineTags) {
                found.add("AiAPI.processInlineTags (inline observer broken)");
            }
        } catch (Throwable t) {
            found.add("AiAPI not found: " + t);
        }
    }

    /**
     * 检查 {@code PlayerList.m_240416_}（广播系统消息）。
     * <p>这一项跟随 Minecraft 版本，而不是 Verity。用 SRG 名查，
     * 因为 mixin 里写的就是它。
     */
    private static void checkPlayerList(List<String> found) {
        try {
            Class<?> clazz = Class.forName("net.minecraft.server.players.PlayerList",
                    false, MixinSelfCheck.class.getClassLoader());
            boolean hasBroadcast = false;
            for (Method method : clazz.getDeclaredMethods()) {
                if ("m_240416_".equals(method.getName()) && method.getParameterCount() == 2) {
                    hasBroadcast = true;
                    break;
                }
            }
            if (!hasBroadcast) {
                found.add("PlayerList.m_240416_ (chat truncation inactive)");
            }
        } catch (Throwable t) {
            found.add("PlayerList not found: " + t);
        }
    }

    /**
     * 检查 {@code AudioHudRenderer.onRenderOverlay}（左下角录音提示）。
     *
     * <h3>这一项只能查到「方法在不在」</h3>
     * {@code AudioHudTextMixin} 的注入点是那个方法<b>体内</b>的两次
     * {@code GuiGraphics.m_280056_} 和一次 {@code Font.m_92895_}。
     * 反射看不到方法体，所以这里查不出调用点有没有变化。
     * <p>真正的判据是运行期表现：按语音键录音时，左下角显示
     * {@code ● 说些什么……} 就是生效了。
     *
     * <h3>2026-12-12 已实机验证通过</h3>
     * 三条注入全部命中：两层文字都是中文，且居中位置正确
     * （说明 {@code @WrapOperation} 那条宽度接管也生效了——
     * 若只有文字变了、宽度没跟上，会看出明显偏左）。
     * <p>所以<b>以后这里再变回英文，就一定是注入落空</b>，而不是「本来就没做」。
     * 用 {@code javap -c} 看 {@code onRenderOverlay} 里 {@code m_280056_}
     * 还有几处、顺序变没变，以及 {@code m_92895_} 是否还在。
     *
     * @param found 收集问题的列表
     */
    private static void checkAudioHud(List<String> found) {
        try {
            Class<?> clazz = Class.forName("varmite.verity.client.AudioHudRenderer",
                    false, MixinSelfCheck.class.getClassLoader());
            boolean hasOverlay = false;
            for (Method method : clazz.getDeclaredMethods()) {
                // 目标是 public static void onRenderOverlay(RenderGuiOverlayEvent.Post)
                if ("onRenderOverlay".equals(method.getName())
                        && method.getParameterCount() == 1
                        && method.getReturnType() == void.class) {
                    hasOverlay = true;
                    break;
                }
            }
            if (!hasOverlay) {
                found.add("AudioHudRenderer.onRenderOverlay "
                        + "(recording HUD label stays English)");
            }
        } catch (Throwable t) {
            found.add("AudioHudRenderer not found: " + t);
        }
    }
}
