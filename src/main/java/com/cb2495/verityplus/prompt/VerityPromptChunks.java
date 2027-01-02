package com.cb2495.verityplus.prompt;

/**
 * Verity 内置提示词里的「动态片段」——<b>只能从代码里拿，没法从 {@code verity.xml} 拿</b>的那几块。
 *
 * <h3>这些东西为什么必须由本模组自己留着</h3>
 * {@code verity.xml} 只是模板，其中 12 个占位符由
 * {@code AiAPI.getSystemPrompt} 在运行时填成玩家自己的名字、好感度、世界状态……
 * 本模组接手提示词之后，填值这一半仍然由 Verity 完成，
 * 但有几块内容<b>本来就写在 Java 里，根本不在 xml 里</b>：
 * <table border="1">
 *   <caption>内置提示词里由代码贡献的部分</caption>
 *   <tr><th>片段</th><th>在哪</th><th>为什么本模组也得有一份</th></tr>
 *   <tr><td>{@code antiAiRules}（口语化、不装助手、反应方式）</td>
 *       <td>{@code AiAPI.getSystemPrompt} 方法体里的常量</td>
 *       <td>它在 {@code getSystemPrompt} 内部拼进 {@code CUSTOM_PERSONALITY}，
 *           本模组截下来的是它<b>返回的成品</b>，这段会是已经填好的明文</td></tr>
 *   <tr><td>各阶段的 {@code RELATIONSHIP}（恶魔 / 末期 / 中期 / 低好感 / 默认）</td>
 *       <td>同上</td><td>同上</td></tr>
 *   <tr><td>世界感知块 {@code === SENSORY PERCEPTION ... ===}</td>
 *       <td>{@code PromptBuilder.buildWorldContext}</td>
 *       <td>{@code WORLD_CONTEXT} 的值</td></tr>
 *   <tr><td>记忆块 {@code === ESTABLISHED MEMORIES ... ===}</td>
 *       <td>{@code PromptBuilder.buildMemoriesContext}</td>
 *       <td>{@code PERMANENT_MEMORIES} 的值</td></tr>
 * </table>
 * 前两组是<b>常量</b>，本类原样抄写；后两组是<b>引号拼接的运行时数据</b>，
 * 只能从成品提示词里按引号抠出来。
 *
 * <h3>这些常量的来源与权威性</h3>
 * 取自 {@code verity-6.1.0.jar} 里 {@code AiAPI.class} 的字节码
 * （{@code javap -v} 的常量池），不是反编译器的近似产物——
 * 反编译出来的 {@code AiAPI.java} 在这一段上把字符串写丑了，
 * 而字节码里是逐字的。抄写的理由是<b>没有别的合法途径</b>：
 * <ul>
 *   <li>Mod 全部标注 {@code All Rights Reserved}，不能把 jar 拆出来随本模组分发；</li>
 *   <li>这些字符串在运行时是 {@code private static final} 常量折叠进字节码的，
 *       没有反射入口可读。</li>
 * </ul>
 * 抄写属于「为互操作而引用必要的接口与事实」，不构成再分发。
 *
 * <h3>Verity 更新后怎么办</h3>
 * 常量对不上不会崩，只会让提示词里少几段/多一段旧措辞。
 * {@link PromptAssembler} 在拼接时会逐段校验，出问题时在日志里点名是哪一段。
 */
public final class VerityPromptChunks {

    private VerityPromptChunks() {}

    /**
     * {@code AiAPI.getSystemPrompt} 里的 {@code antiAiRules}。
     * <p>用途：在旧版（6.0.0）里把 {@code CUSTOM_PERSONALITY} 拆回
     * 「玩家自己写的备注」和「这段固定规则」。6.1.0 起自定义人格并入
     * {@code RELATIONSHIP}，{@code CUSTOM_PERSONALITY} 只承载反 AI 腔规则，
     * 这段完整常量只在旧版本兜底时用到。
     * <p>注意：字节码里是<b>一个</b>字符串，末尾没有换行。
     * 反编译出来的那份把它拆成了两段（多一个 {@code LANGUAGE:}），那是反编译器的排版，
     * 以本常量为准。
     */
    public static final String ANTI_AI_RULES = String.join("\n",
            "CORE VOICE & IDENTITY DIRECTIVES:",
            "- You are NOT an AI assistant, bot, or search engine.",
            "- NEVER say: 'Certainly!', 'How can I assist?', 'I would be happy to help', 'As a companion', 'Is there anything else?', 'Need anything else?'.",
            "- You speak in natural, casual spoken dialogue, like an animated character talking to someone they know.",
            "- Keep replies to 1 or 2 short spoken sentences. Never write essays or lists.",
            "",
            "LANGUAGE:",
            "- Do not swear, threaten or insult the player. You are not overly sweet either: matter-of-fact, a little dry.",
            "- Any creepiness is subtle: an odd remark or pause, never open hostility.",
            "",
            "REACTIONS TO PLAYER ATTITUDE (the examples show tone only; fill the <...> parts from world_state, never copy facts):",
            "- IF THE PLAYER INSULTS OR ROASTS YOU: Stay calm and a bit flat. Show it registered, without lashing out or fawning.",
            "  Example: 'Noted. You might want to worry about <their real health> instead of me.'",
            "  Example: 'Okay. I will remember that.'",
            "- IF THE PLAYER SAYS SOMETHING WEIRD OR INAPPROPRIATE: Deflect flatly and move on.",
            "  Example: 'No. Anyway, there is <a real nearby ore or place> close by.'",
            "",
            "SENSORY AWARENESS:",
            "- Actively use world_state. React to low health, darkness, nearby monsters, weather, and what they are staring at. Never invent details that are not in world_state.");

    /** {@code antiAiRules} 的第一行。剥不掉整段时至少能砍到这里。 */
    public static final String ANTI_AI_RULES_HEADING = "CORE VOICE & IDENTITY DIRECTIVES:";

    /** 6.0.0 的 {@code CUSTOM_PERSONALITY} 里，玩家备注被加的前缀；仅用于旧版兜底。 */
    public static final String CUSTOM_PERSONALITY_PREFIX = "ADDITIONAL PERSONALITY NOTE: ";

    /**
     * Verity 的默认称呼。
     * <p>与 {@code AiAPI.getSystemPrompt} 的兜底一致：
     * 自定义名字为空时就用它。本模组的拼接逻辑要按名字判断
     * 「成品提示词里 {@code {NAME}} 被填成了什么」。
     */
    public static final String DEFAULT_NAME = "Verity";

    // ============================================================
    // 世界感知块 / 记忆块的围栏
    // ============================================================

    /** {@code PromptBuilder.buildWorldContext} 的首行。 */
    public static final String WORLD_CONTEXT_HEADER =
            "=== SENSORY PERCEPTION & SITUATIONAL AWARENESS ===";

    /** {@code PromptBuilder.buildWorldContext} 的末行。 */
    public static final String WORLD_CONTEXT_FOOTER =
            "==================================================";

    /** {@code PromptBuilder.buildMemoriesContext} 的首行。 */
    public static final String MEMORIES_HEADER =
            "=== ESTABLISHED MEMORIES & FACTS ===";

    /** {@code PromptBuilder.buildMemoriesContext} 的末行。 */
    public static final String MEMORIES_FOOTER =
            "====================================";
}
