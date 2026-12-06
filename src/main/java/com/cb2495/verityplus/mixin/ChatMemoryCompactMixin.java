package com.cb2495.verityplus.mixin;

import com.cb2495.verityplus.prompt.MemoryCompactor;

import dev.langchain4j.data.message.ChatMessage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.List;

/**
 * 在 Verity 每次写入聊天记忆时，把 AI 的双语回复压成只留英文段。
 *
 * <h3>为什么挂在 {@code updateMessages}</h3>
 * {@code MinecraftChatMemoryStore.updateMessages(Object, List<ChatMessage>)}
 * 是 Verity <b>唯一</b>写聊天记忆的地方：它把收到的列表序列化成 JSON 落盘。
 * 在参数上动手，等于「写进去的就是压缩过的」——玩家不需要退出存档，
 * 也不用再点一次按钮，压缩是持续的、自动的。
 *
 * <h3>为什么用 {@code @ModifyVariable} 而不是 {@code @ModifyReturnValue}</h3>
 * 目标方法是 {@code void}，没有返回值可改。要改的是入参。
 *
 * <h3>为什么 {@code argsOnly = true} 且 {@code ordinal = 0}</h3>
 * 方法有两个参数：{@code Object memoryId} 和 {@code List<ChatMessage> messages}。
 * {@code argsOnly = true} 排除 {@code this}；{@code ordinal = 0} 取第 0 个参数——
 * 但第 0 个参数是 {@code memoryId}，类型是 Object，不是 List。
 * 所以这里靠<b>类型</b>定位而不是序号：处理方法声明成 {@code List}，
 * Mixin 只会匹配类型兼容的那个参数。{@code ordinal} 因此写 1
 * （在方法自己的参数序列里，List 是第二个）。
 *
 * <h3>失败时的表现</h3>
 * {@code require = 0}：注入点对不上就静默不压缩，记忆照常保存原文。
 * 压缩本身也是「改不了就原样通过」，见 {@link MemoryCompactor#compact}。
 */
@Mixin(targets = "varmite.verity.entity.llm.store.chat.MinecraftChatMemoryStore", remap = false)
public class ChatMemoryCompactMixin {

    /**
     * 把要落盘的 AI 消息换成压缩过的。
     *
     * @param messages 即将写入记忆的消息列表（原顺序）
     * @return 压缩后的新列表；无需压缩时原样返回同一个对象
     */
    @ModifyVariable(
            method = "updateMessages(Ljava/lang/Object;Ljava/util/List;)V",
            at = @At("HEAD"),
            argsOnly = true,
            ordinal = 0,
            require = 0,
            remap = false)
    private List<ChatMessage> verityplus$compactBilingual(List<ChatMessage> messages) {
        return MemoryCompactor.compact(messages);
    }
}
