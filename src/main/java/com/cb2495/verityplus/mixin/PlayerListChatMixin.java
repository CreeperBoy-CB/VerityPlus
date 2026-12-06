package com.cb2495.verityplus.mixin;

import com.cb2495.verityplus.prompt.PromptOverride;

import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * 让聊天栏只显示中文段。
 *
 * <h3>为什么用 {@code @ModifyVariable} 而不是 {@code @ModifyArg}</h3>
 * 前两版都写成了 {@code @ModifyArg(at = @At(INVOKE, target = "...m_240416_"))}，
 * <b>两次都没生效</b>，日志里一条 {@code displayComponent} 都没有。
 * 原因是同一个误解：
 * <blockquote>
 * {@code @ModifyArg} 改的是「<b>本方法体内</b>对某个方法的调用所传的参数」。
 * </blockquote>
 * {@code m_240416_(Component, boolean)} 的方法体只有三行——
 * 把自己转发给 {@code m_240502_(Component, Function, boolean)}——
 * <b>它不会调用自己</b>，所以指向自己的 {@code INVOKE} 永远匹配不到。
 * <p>{@code PlayTtsPayload} 那次也是同一个错，只是当时改成了别的方案、
 * 没有意识到是同一类问题。
 *
 * <h3>正确的手段</h3>
 * {@code @ModifyVariable} 直接改「这个方法的某个参数/局部变量」，
 * 不要求方法体里有任何调用。参数是 {@code (Component message, boolean overlay)}，
 * {@code message} 是第一个，{@code ordinal = 0} 且类型是 {@code Component}，
 * 用 {@code argsOnly = true} 表示只看参数、不看方法体里的临时变量。
 *
 * <h3>为什么这是全场最危险的一处</h3>
 * {@code broadcastSystemMessage} 是<b>整个游戏</b>共用的系统消息广播入口，
 * 别的模组和服务端提示都走它。筛选条件写死在
 * {@link PromptOverride#displayComponent} 里：必须以「配置里的 Verity 名字」开头、
 * 且含 {@code |||}。任何一条不满足就原样返回——最坏结果是「不截断」，
 * 而不是「把别人的消息改坏」。
 */
@Mixin(targets = "net.minecraft.server.players.PlayerList")
public class PlayerListChatMixin {

    /**
     * 把广播出去的 {@code message} 参数换成只有中文段的那一份。
     *
     * <h3>为什么不是 static（这条又踩了一次）</h3>
     * {@code PlayerList.m_240416_} 是<b>实例方法</b>（{@code public void}，
     * 没有 {@code static}）。Mixin 要求处理方法的 static 修饰符与目标一致，
     * 写成 {@code static} 会在注入期抛：
     * <pre>
     * InvalidInjectionException: 'static' modifier of handler method does not match
     * target in net/minecraft/server/players/PlayerList::verityplus$displayOnly
     * </pre>
     * <p>本项目在这一点上错过三次：{@code AiAPI.getSystemPrompt}（是 static，
     * 当时漏写 static）、{@code PlayTtsPayload}（是构造器，写对了）、
     * 以及这里（是实例方法，却又写成了 static）。
     * <p><b>写 mixin 处理方法的第一个问题永远是「目标方法是 static 还是实例的」</b>，
     * 用 {@code javap -p} 看一眼目标签名就能确定，别凭猜。
     *
     * @param message 方法的第一个参数（{@code Component}）
     * @return 截断后的消息；不该处理时原样返回
     */
    @ModifyVariable(
            method = "m_240416_(Lnet/minecraft/network/chat/Component;Z)V",
            at = @At("HEAD"),
            argsOnly = true,
            ordinal = 0)
    private Component verityplus$displayOnly(Component message) {
        return PromptOverride.displayComponent(message);
    }
}
