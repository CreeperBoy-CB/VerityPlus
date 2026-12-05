package com.cb2495.verityplus.prompt;

/**
 * 自定义提示词（{@code verity.md}）与本模组关系的集中说明。
 *
 * <h3>现状：提示词<b>换不掉</b>，能做的只有聊天栏那一半</h3>
 * 目标是用 {@code verity.md} 替代 Verity 内置的 {@code verity.xml}。
 * 这件事在 Forge 1.20.1 上做不到。下面把查到的东西按证据强度记下来，
 * 免得以后重复踩。
 *
 * <h3>为什么换不掉</h3>
 * <ol>
 *   <li><b>提示词在服务端拼</b>。{@code AiAPI.getSystemPrompt} 在服务端的
 *       AI 调用链里运行，API 请求也是服务端发的。本模组的 {@code mods.toml}
 *       写的是 {@code side = "CLIENT"}，服务端根本不加载。</li>
 *   <li><b>取资源的方式是"自己类"的 classloader</b>。原版调的是
 *       {@code PromptBuilder.class.getResourceAsStream("/prompts/verity.xml")}。
 *       {@code Class.getResourceAsStream} 只看<b>这一个类所属的</b> classloader，
 *       而 Forge 给每个模组独立的 {@code TransformingClassLoader}。
 *       实测：两个 jar 各自带同名资源时，A 的类永远读到 A 的那份；
 *       即使把两个 jar 塞进同一个 classloader，也是按 classpath 顺序取<b>第一个</b>，
 *       "后加载的覆盖先加载的"不成立。</li>
 *   <li><b>方法替换这条路也不通</b>。{@code getSystemPrompt} 是
 *       {@code private static}、没有扩展点；{@code MethodHandleNatives} 在
 *       OpenJDK（Temurin 17/21/26、Zulu 17/21 都验过）里<b>没有</b>能原地重定义方法的入口
 *       ——那是 Android ART 的扩展，不是 OpenJDK 的。</li>
 *   <li><b>Mixin 也救不了</b>。Mixin 本身在 Forge 1.20.1 里是有的
 *       （GeckoLib 这类模组的 jar 里就带 {@code MixinConfigs} 清单项），但
 *       0.8.5 的 {@code MixinPlatformAgentMinecraftForge.getMixinContainers()}
 *       <b>直接 return null</b>，ModLauncher 下普通模组的 mixin 配置没有任何代码去读。</li>
 * </ol>
 *
 * <h3>已经做到的那一半</h3>
 * {@code |||} 双语格式的显示侧由 {@code ChatFilter.splitBilingual} 处理：
 * 聊天栏只留前半段，并剥掉残留的 {@code [表情]} / {@code [sound:...]}。
 * <p><b>TTS 仍然念整句</b>：{@code AiManager.queryAI} 把同一个字符串既发给
 * {@code PlayTtsPayload}（TTS）、又发进聊天栏，两者是同一个值。
 * 那个包由 Verity 自己的 {@code PlayTtsPayload.handle} 消费
 * （{@code ctx.setPacketHandled(true)} 无条件吃掉），Forge 没有客户端事件
 * 能拦到它。所以在换掉提示词之前，"聊天栏只显示中文"是有意义的；
 * 一旦真的换成双语提示词，TTS 就会把中文也念出来——这是<b>换提示词的前置代价</b>。
 *
 * <h3>占位符：已经核对过，完全兼容</h3>
 * {@code verity.md} 用到的 9 个占位符全部是 {@code AiAPI} 现有
 * {@code Map.ofEntries} 的键：
 * <ul>
 *   <li>{@code {NAME}}、{@code {RELATIONSHIP}}、{@code {CUSTOM_PERSONALITY}}</li>
 *   <li>{@code {current_karma}}（旧模板叫 {@code {KARMA}}）</li>
 *   <li>{@code {DEMON_LOOSE}}、{@code {EXPRESSIONS}}</li>
 *   <li>{@code {WORLD_CONTEXT}}、{@code {PERMANENT_MEMORIES}}、
 *       {@code {current_formatted_date}}</li>
 * </ul>
 * 旧模板里有、新模板不需要的两个：{@code {FIRST_FACE}}、{@code {MESSAGE_LENGTH}}。
 * 也就是说<b>只要能把文件换掉，填充层本身不用改</b>——障碍只在"怎么换掉文件"。
 *
 * <h3>如果哪天有了办法</h3>
 * 唯一的干净路径是<b>取得作者授权后直接替换 Verity jar 内的
 * {@code /prompts/verity.xml}</b>。换的时候注意：文件名仍叫 {@code .xml}、
 * 内容是 Markdown；原版只是把读出的文本当字符串做占位符替换，
 * 不按 XML 解析，所以不会崩。
 */
public final class PromptOverride {

    private PromptOverride() {}

    /** 双语分隔符。自定义提示词要求：前半段显示、后半段朗读。 */
    public static final String SEPARATOR = "|||";
}
