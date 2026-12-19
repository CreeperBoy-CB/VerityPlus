package com.cb2495.verityplus.mixin;

import com.cb2495.verityplus.config.VerityPlusWorldData;
import com.cb2495.verityplus.util.Log;

import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import varmite.verity.entity.llm.AiAPI;

/**
 * 路线结算后，Verity 的人格不再按「天数」判断。
 *
 * <h3>为什么需要这个</h3>
 * {@code AiAPI.getSystemPrompt} 里的判断链是这样（按字节码还原）：
 * <pre>
 * if (demonLoose)                                    ① 怪物形态
 * else if (currentDay &gt;= maxDays - 1 &amp;&amp; maxDays &gt; 1)  ② 临崩
 * else if (currentDay &gt;= max(1, maxDays / 2))         ③ 紧张预警
 * else if (currentKarma &lt; 7.0f)                       ④ 冷淡
 * else                                                ⑤ 平常
 * </pre>
 * <p><b>②③ 只看天数，而且都没有上限。</b> 默认 {@code maxDays = 5}：
 * 第 4 天起永远是 ②，第 6 天、第 10 天也一样。原作者显然假设
 * 「demon 出现后故事就结束了」，没人写过分支。
 * <p>结果就是：玩家明明已经和 Verity 和解（或击败了 demon），
 * 第 6 天它还在用 crazy / evil 一类表情，说「有什么东西要从里面挣脱出来」。
 * 这在本模组的「感化」路线下尤其突兀——玩家做了和解，却看不到任何变化。
 *
 * <h3>改法：把这一个参数改小</h3>
 * 只对 {@code currentDay} 这个形参动手：路线结算之后，把它换成一个
 * 足够小的值，于是 ②③ 两个条件都不成立，判断直接落到 ④/⑤——
 * 也就是<b>按 Karma 决定</b>。这就是玩家要的：
 * <pre>
 * 感化 + karma 高  → ⑤ 平常（happy / neutral）
 * 感化 + karma 低  → ④ 冷淡
 * </pre>
 *
 * <h3>为什么是 {@code @ModifyVariable} 而不是 {@code @ModifyExpressionValue}</h3>
 * {@code ModifyExpressionValue.md} 列的注入点只有 {@code INVOKE} / {@code FIELD} /
 * {@code CONSTANT} / {@code NEW}，<b>不含局部变量读取</b>。
 * 而这里要改的 {@code currentDay} 在字节码里是 {@code lload_3}，读的是形参。
 * 改形参本身用 {@code @ModifyVariable}，它是 Mixin 原生注解
 * （MixinExtras 里没有，别去 wiki 找）。
 *
 * <h3>为什么安全</h3>
 * <ul>
 *   <li>只影响 {@code getSystemPrompt} <b>内部</b>看到的天数，
 *       不改存档、不改 {@code level.getGameTime()}，别处读到的天数都是真的；</li>
 *   <li>只在本存档<b>路线已结算</b>时生效。没选路线、或还没结算时，
 *       原样返回，行为完全等同原版；</li>
 *   <li>{@code demonLoose} 那一档不受影响：demon 在场时仍然是怪物人格，
 *       它排在这条判断链最前面。</li>
 * </ul>
 *
 * <h3>签名依据（{@code javap} + 官方 javadoc 实测）</h3>
 * <pre>
 * private static String getSystemPrompt(ServerPlayer, VerityEntity, ServerLevel,
 *                                       long currentDay, float karma, boolean demonLoose)
 * descriptor: (L...ServerPlayer;L...VerityEntity;L...ServerLevel;JFZ)Ljava/lang/String;
 *                                                              ^ long，第 4 个参数
 * </pre>
 * <p>{@code @ModifyVariable} 的 {@code index} 按<b>槽位</b>数是 3
 * （0=player, 1=verity, 2=level, 3=currentDay）。非 static 方法的话还要 +1，
 * 但这里是 {@code static}，所以就是 3。
 *
 * <p><b>处理器后面那些参数是「目标方法的参数」</b>。官方 javadoc
 * （{@code ModifyVariable}）原话：
 * <pre>
 * Like other injectors, the callback signature can optionally include
 * the target method arguments by simply appending them to the handler
 * method signature.
 * </pre>
 * 按 Mixin 惯例是<b>全部按声明顺序追加</b>，所以这里把四个参数
 * （{@code currentDay, karma, demonLoose} 之外的 {@code player, verity, level}）
 * 一并写上，末尾取 {@code level}。
 * <p>曾经想过只追加 {@code level} 一个，但 Mixin 不会替你挑选——
 * 它按顺序逐个比对，少写一个就会判 {@code InvalidInjectionException}。
 */
@Mixin(value = AiAPI.class, remap = false)
public class AiApiPersonalityMixin {

    /**
     * 路线结算后用来「压掉」天数判断的值。
     *
     * <p>选 0 而不是负数：0 不会被任何 {@code >=} 条件命中，
     * 又不会让别处基于天数的减法得出离奇的结果。
     * 万一将来 Verity 往这个参数上再加什么依赖，0 也是「第 0 天」这个
     * 语义上最少意外的值。
     */
    private static final long ROUTE_LOCKED_DAY = 0L;

    /**
     * 把 {@code currentDay} 换成 0（仅当路线已结算）。
     *
     * @param currentDay 原本的天数（被改的那个变量）
     * @param player     目标方法参数 1，不用，但必须按顺序写
     * @param verity     目标方法参数 2，不用，但必须按顺序写
     * @param level      目标方法参数 3，用来读本存档的路线数据
     * @param karma      目标方法参数 4，不用，但必须按顺序写
     * @param demonLoose 目标方法参数 5，不用，但必须按顺序写
     * @return 路线已结算时返回 {@link #ROUTE_LOCKED_DAY}，否则原值
     */
    @ModifyVariable(
            method = "getSystemPrompt",
            at = @At("HEAD"),
            argsOnly = true,
            index = 3,
            require = 0,
            remap = false)
    private static long verityplus$ignoreDayAfterRoute(
            long currentDay,
            net.minecraft.server.level.ServerPlayer player,
            varmite.verity.entity.verity.VerityEntity verity,
            ServerLevel level,
            float karma,
            boolean demonLoose) {

        if (level == null) return currentDay;
        if (!VerityPlusWorldData.routeLocked(level)) return currentDay;

        // 只在第一次生效时打一行日志，避免每轮对话刷屏
        if (logOnce) {
            logOnce = false;
            Log.info("[Route] PERSONALITY_BY_KARMA | ROUTE="
                    + VerityPlusWorldData.name(VerityPlusWorldData.route(level))
                    + " | DAY " + currentDay + " -> " + ROUTE_LOCKED_DAY);
        }
        return ROUTE_LOCKED_DAY;
    }

    /** 只打一次日志的闸门。 */
    private static boolean logOnce = true;
}
