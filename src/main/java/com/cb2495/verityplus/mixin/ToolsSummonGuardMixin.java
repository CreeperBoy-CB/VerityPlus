package com.cb2495.verityplus.mixin;

import com.cb2495.verityplus.config.VerityPlusWorldData;
import com.cb2495.verityplus.util.Log;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;

import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import varmite.verity.entity.llm.actions.Tools;
import varmite.verity.event.WorldSpawnData;

/**
 * 路线 2（击败）结算后，禁止 Verity 自己再召唤 demon。
 *
 * <h3>被改的是什么</h3>
 * {@code Tools.transform_next_day()} 是 LLM 的工具方法，描述是
 * 「Schedule your demon transformation for the next in-game day.
 * Only when the player has seriously betrayed or abandoned you and karma is very low.」
 * <p>它内部只有两处校验：
 * <pre>
 * if (hasProvokedSpawn) return "Already transformed once.";
 * if (level.getDifficulty() != PEACEFUL) {
 *     data.transformFollowingDay = true;
 *     data.timeWillSpawn = currentDay + 1;
 *     return "Transformation scheduled.";
 * }
 * </pre>
 * <b>没有任何一处看 Karma。</b>「只在 karma 很低时用」纯粹写在工具描述里，
 * 是给模型的提示，不是强制条件。
 *
 * <h3>这条路径现在确实是开着的</h3>
 * Verity 有两条独立的召唤路径，各有各的一次性标志：
 * <pre>
 * 自然路径  currentDay &gt;= DAY_COUNT      守卫 hasHostileDaySpawn
 * 挑衅路径  transformFollowingDay = true  守卫 hasProvokedSpawn
 * </pre>
 * 实测存档里 {@code hasHostileDaySpawn=1}、{@code hasProvokedSpawn=0}——
 * 自然路径已经封死，<b>挑衅路径从来没被用过，一直开着</b>。
 * 玩家只要把 Verity 收回背包再放出来（新实体的 {@code hasTransformed} 是 false），
 * LLM 就能靠这条路径把 demon 再召唤一次。
 *
 * <h3>为什么改返回值而不是拦中间那两句</h3>
 * 判定点在 {@code serverCall} 的 lambda 里（{@code lambda$transform_next_day$16}），
 * 那是编译器生成的名字，Verity 改一行就会变成 {@code $17}。挂在
 * {@code transform_next_day} 这个<b>稳定方法名</b>的出口上，
 * 用 {@code @ModifyReturnValue} 改结果，不依赖 lambda 名。
 *
 * <h3>为什么返回一句话而不是抛异常</h3>
 * 工具返回值会被模型看到。返回一句明确的拒绝理由，模型就会转述给玩家
 * （"I can't do that anymore." 之类），比静默失败好得多。
 *
 * <h3>签名（踩过一次崩，2026-12-13）</h3>
 * {@code javap -p} 实测目标是 {@code java.lang.String transform_next_day()}：
 * 实例方法、<b>无参</b>、返回 {@code String}。
 *
 * <p>第一版写成了 {@code (String result, Tools self)}，想用接收者读 {@code level} 字段，
 * 结果启动就崩：
 * <pre>
 * @ModifyReturnValue ... has an invalid signature.
 * Found 1 unexpected additional method arguments: (Tools)
 * </pre>
 * <p>原因在 {@code ModifyReturnValue.md} 那句定义：
 * 「receives the value about to be returned <b>(optionally followed by the
 * enclosing method's parameters)</b>」——只能追加<b>所在方法的参数</b>。
 * {@code transform_next_day()} 是无参方法，所以<b>什么都不能追加</b>，
 * 接收者也不行。（{@code @WrapOperation} 才需要接收者，两者规则不同。）
 *
 * <p>正确做法是用 {@link org.spongepowered.asm.mixin.Shadow} 直接拿字段。
 */
@Mixin(value = Tools.class, remap = false)
public class ToolsSummonGuardMixin {

    /**
     * {@code Tools.level}，工具执行时的服务端世界。
     * <p>它是 {@code public} 的，用 {@code @Shadow} 声明成同名字段即可访问。
     * <p>生命周期：{@code AiAPI.ask} 在构造 {@code Tools} 时就把
     * {@code player} / {@code level} / {@code server} 三个字段都赋好了，
     * 所以进到工具方法里时它一定非空（除非调用方漏设）。
     */
    @Shadow
    public ServerLevel level;

    /**
     * 路线 2 结算后，把 {@code transform_next_day} 的结果换成拒绝。
     *
     * <h3>为什么光改返回值不够</h3>
     * {@code transform_next_day} 内部会<b>先改状态再返回</b>：
     * <pre>
     * data.transformFollowingDay = true;
     * data.timeWillSpawn = currentDay + 1;
     * return "Transformation scheduled.";
     * </pre>
     * 只把返回值换成拒绝的话，{@code transformFollowingDay} 已经是 {@code true} 了，
     * 第二天 demon 照样会出来——模型听到的是拒绝，玩家看到的是 demon。
     * 所以这里必须<b>把状态改回去</b>。
     *
     * <p>其余情况原样返回，不影响路线 1（感化）和未选路线的行为。
     *
     * @param result 原方法返回的描述串（被拦时是拒绝理由）
     * @return 被禁止时是拒绝理由，否则原值
     */
    @ModifyReturnValue(
            method = "transform_next_day",
            at = @At("RETURN"),
            require = 0,
            remap = false)
    private String verityplus$forbidSummon(String result) {
        ServerLevel world = this.level;
        if (world == null) return result;

        // 已被禁止的结算路线单独给出原因；未选路线仍保持原版。
        if (!VerityPlusWorldData.summonForbidden(world)) return result;
        WorldSpawnData data = WorldSpawnData.get(world);
        if (VerityPlusWorldData.routeLocked(world)
                && VerityPlusWorldData.route(world) == VerityPlusWorldData.ROUTE_CALM) {
            Log.info("[Route] SUMMON_BLOCKED | ROUTE=CALM");
            if ("Transformation scheduled.".equals(result)) {
                data.transformFollowingDay = false;
                data.timeWillSpawn = 0L;
                data.setDirty();
            }
            return "You cannot transform into a Demon anymore.";
        }

        // 原方法如果本来就没成功（Already transformed once / Peaceful），
        // 保持它的原话，别把真实原因盖掉
        if (!"Transformation scheduled.".equals(result)) return result;

        // 关键：原方法已经把状态改掉了，这里撤回。
        // Verity 6.1.0 起这两个字段在存档级 WorldSpawnData 里，写回后标脏保存。
        data.transformFollowingDay = false;
        data.timeWillSpawn = 0L;
        data.setDirty();

        Log.info("[Route] SUMMON_BLOCKED | ROUTE=FIGHT | STATE_REVERTED");
        return "You cannot transform anymore. They already put you down once.";
    }
}
