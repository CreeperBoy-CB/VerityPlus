package com.cb2495.verityplus.mixin;

import com.cb2495.verityplus.util.Log;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.GameRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import varmite.verity.entity.verity.VerityEntity;

/**
 * 阻止 Verity 在「第 5 天之后」无条件冻结昼夜循环。
 *
 * <h3>被拦的是哪一句</h3>
 * {@code VerityEntity.tick()}（混淆名 {@code m_8119_}）里：
 * <pre>
 * long currentDay = serverLevel.getGameTime() / 24000L;
 * float currentKarma = WorldSpawnData.get(serverLevel).verityKarma;
 * if (currentDay &gt;= DAY_COUNT &amp;&amp; currentKarma &lt; 9000.0f) {
 *     if (gamerule(doDaylightCycle).get() &amp;&amp; !server.isDedicatedServer()) {
 *         gamerule(doDaylightCycle).set(false, server);     // ← 要拦的就是这一句
 *     }
 *     if (... &amp;&amp; !hasTransformed &amp;&amp; transformIntoDemon(player2, false)) { ... }
 * }
 * </pre>
 *
 * <h3>为什么它是个问题</h3>
 * 两个条件里，{@code currentKarma < 9000.0f} <b>恒为真</b>：Karma 的取值范围是
 * 0~20（{@code ModEvents.updateAndSyncKarma} 用 {@code Mth.clamp(…, 0, 20)}，
 * {@code /changekarma} 也限制在 0~20）。9000 这个数比上限大 450 倍，
 * 看起来是原作者的笔误，实际效果等于「只有一个条件：天数 ≥ DAY_COUNT」。
 * <p>于是第 5 天之后的<b>每一 tick</b>都会走一遍这个块，把 {@code doDaylightCycle}
 * 关掉——<b>不管 demon 有没有真的生成</b>。{@code transformIntoDemon} 因为
 * {@code hasHostileDaySpawn} 已经置位而返回 {@code false}，也照样关过了。
 * <p>实测（2026-12-13）：本模组把规则设成 {@code true} 之后，
 * 时间只走了 1 tick 就停了（{@code 143500 → 143501}），存档里又是 {@code false}。
 *
 * <h3>原作者的意图（按用户说明）</h3>
 * 这个块是个<b>保险</b>：变异只发生在「Verity 被放到世界里」之后，
 * 如果玩家一直把 Verity 收在背包里，怪物就不该出现。作者用「关掉昼夜循环」
 * 来保证即使 demon 生成失败、世界也已经进入夜晚的那种状态，
 * 不至于出现「白天突然冒出一只怪」的割裂感。
 * <p><b>Verity JE 已经停更</b>，这份代码不会再有变化，所以可以放心改。
 *
 * <h3>为什么改成「只在真要生成 demon 时才冻」</h3>
 * 真正把世界拽进黑夜的是 {@code transformIntoDemon} 里的
 * {@code serverLevel.setDayTime(currentDay * 24000 + 18000)}，那一句<b>保留</b>——
 * 它是 demon 登场的正当演出。需要去掉的只是外面那句「无论成不成先关掉时间」的预关闭。
 * <p>改完之后：
 * <ul>
 *   <li>第 5 天之后平时时间正常流动；</li>
 *   <li>demon 真的被放出来时，{@code setDayTime} 把世界拽到半夜，演出不变；</li>
 *   <li>{@code hasHostileDaySpawn} 等一次性标志照旧生效，Verity 收在背包里时
 *       不会凭空冒出怪物——因为 {@code transformIntoDemon} 根本没被调用。</li>
 * </ul>
 *
 * <h3>为什么不拦 {@code setDayTime}</h3>
 * 那是 demon 登场的一部分，拦掉就没有「突然入夜」的压迫感了。
 * 本模组在 demon 消失时会把时间拨回黎明（{@code TimeCycleRestore}）。
 *
 * <h3>target 字符串的写法（踩过一次崩）</h3>
 * 第一版写成了：
 * <pre>
 * "Lnet/minecraft/world/level/GameRules$BooleanValue;m_46246_:(Z...)V"
 *                                                  ^^^^^^^^ 多了一个冒号
 * </pre>
 * 启动直接崩在 PREINJECT：
 * <pre>
 * InvalidMemberDescriptorException: Invalid name: m_46246_:
 * Mixin apply failed ... VerityDaylightCycleMixin -> varmite.verity.entity.verity.VerityEntity
 * </pre>
 * <p>原因是 Java 字节码里的确写作 {@code Owner;name:desc}，但 Mixin 的 target
 * <b>不用那个冒号</b>：{@code ;} 之后直接跟方法名，紧接着是参数列表。
 * 用 {@code MemberInfo.parse} 跑离线探针看得最清楚：
 * <pre>
 * 带冒号 -> owner=...$BooleanValue  name=m_46246_:   desc=(Z...)V   ← 名字混进了冒号
 * 无冒号 -> owner=...$BooleanValue  name=m_46246_    desc=(Z...)V   ← 正确
 * </pre>
 * 名字随后要过 {@code ^<?[\w\p{Sc}]+>?$} 的校验，冒号不在允许字符里，于是抛错。
 * <p>{@code $}（嵌套类）本身是没问题的，owner 能正确解析成
 * {@code net/minecraft/world/level/GameRules$BooleanValue}。
 *
 * <h3>签名依据（{@code javap} + ASM 探针实测，2026-12-13）</h3>
 * <pre>
 * VerityEntity.m_8119_() 里 m_46246_ 一共出现<b>两次</b>，必须区分：
 *
 *   第 1 处（ordinal = 0）
 *     field: GameRules.f_46140_   ← doDaylightCycle
 *     iconst_0
 *     invokevirtual BooleanValue.m_46246_:(ZLnet/minecraft/server/MinecraftServer;)V
 *
 *   第 2 处（ordinal = 1）
 *     field: GameRules.f_46134_   ← mobGriefing
 *     iconst_0
 *     invokevirtual BooleanValue.m_46246_:(Z...;)V
 * </pre>
 *
 * <p><b>第一版写错了</b>：只写了 {@code @At(target = ...)} 而没写 {@code ordinal}，
 * 于是<b>两处都会被包住</b>；处理器里「参数是 false 就拦」的判据会让
 * <b>{@code mobGriefing} 也一起被拦掉</b>——那是 Verity 在
 * {@code hasTriggeredDay2} 分支里关生物破坏的正常行为，不该动。
 * ASM 探针把两处的上下文都打出来之后才看出来。现在用 {@code ordinal = 0} 只取第一处。
 *
 * <p>为什么不是反过来「遇到 false 都放过、只拦 true」：两处写的都是 false，
 * 光看值分不出来。<b>只能靠位置</b>。
 *
 * <h3>为什么用 ordinal 而不是表达式</h3>
 * 这里要选的是「第几次调用」，不是「参数满足什么条件」，`Expressions.md`
 * 里的条件匹配做不到这件事。Verity 已经停更，第一个 {@code m_46246_} 的位置
 * 不会变；真变了 {@code require = 0} 让它静默失效，而不是让游戏起不来。
 *
 * <h3>处理器签名</h3>
 * 按 {@code WrapOperation.md} 的对照表，{@code m_46246_} 是<b>实例方法</b>
 * （{@code invokevirtual}），所以必须是
 * {@code (Owner, <原参数...>, Operation)}：{@code (BooleanValue, boolean, MinecraftServer, Operation<Void>)}。
 * 返回类型与受包方法一致：{@code void}。
 *
 * <h3>为什么不写 require</h3>
 * 用 {@code require = 0}：Verity 万一被别的来源改动过，匹配不上时静默失效，
 * 不要因此让玩家启动即崩。{@code MixinSelfCheck} 会在启动时把结果报出来。
 */
@Mixin(value = VerityEntity.class, remap = false)
public class VerityDaylightCycleMixin {

    /**
     * 包住 {@code doDaylightCycle.set(...)}（{@code m_8119_} 里第 1 次调用）。
     *
     * <p>只在「写成 false」时跳过这次调用，其它情况原样转发。
     * 这样玩家手动 {@code /gamerule doDaylightCycle false} 不受影响
     * （那条走的是命令，不经过 {@code VerityEntity}），
     * 而 Verity 想关也不管用了。
     *
     * <p>{@code ordinal = 0} 是<b>必需的</b>：不带它会把后面
     * {@code mobGriefing} 那一处（{@code f_46134_}）也包进来。
     * 依据见类注释里的 ASM 探针结果。
     *
     * @param instance 那个 {@code BooleanValue}（不用，保留是为了签名正确）
     * @param value    要设的值；{@code false} 时跳过
     * @param server   原调用传进来的服务器实例，原样转回
     * @param original 原 {@code set} 调用
     */
    @WrapOperation(
            method = "m_8119_",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/GameRules$BooleanValue;m_46246_(ZLnet/minecraft/server/MinecraftServer;)V",
                    ordinal = 0),
            require = 0,
            remap = false)
    private void verityplus$keepDaylightCycle(GameRules.BooleanValue instance, boolean value,
                                              MinecraftServer server, Operation<Void> original) {
        if (!value) {
            // 只在第一次拦到时打日志，否则每 tick 一行会把日志刷爆
            if (logOnce) {
                logOnce = false;
                Log.info("[Mixin] DAYLIGHT_FREEZE_BLOCKED | Verity 想关闭 doDaylightCycle，已阻止");
            }
            return;
        }
        original.call(instance, value, server);
    }

    /** 只打一次日志的闸门；避免每 tick 都往日志里写一行。 */
    private static boolean logOnce = true;
}
