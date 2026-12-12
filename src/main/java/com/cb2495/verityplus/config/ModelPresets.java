package com.cb2495.verityplus.config;

import java.util.List;

/**
 * 第 3 步<b>基础模式</b>（默认）里那两行预设：快速 / 专家。
 *
 * <h3>为什么是「预设」而不是「前两个模型」</h3>
 * Verity 自己就有一对 {@code AiModelPreset}（SMART / FAST），每个提供商各对应一个固定的
 * 模型标识（见 {@code varmite.verity.types.AiModelPreset#getModel}）。玩家在 Verity 的
 * 配置界面里看到的就是「专家 / 快速」两个选项，不是一长串模型名。
 * 所以基础模式照着它做，玩家选的才是 Verity 真正在用的那个模型。
 *
 * <h3>为什么要把这张表抄一份</h3>
 * 我们只在装了 Verity 时才能反射到它的枚举；而这个界面在第 3 步就要用，
 * 做不到「没装就整页空白」。抄一份常量是这里最省事也最稳的做法。
 * 代价是 Verity 升级换了预设模型后这里会不同步——所以 {@link #fallback} 在
 * 查不到预设模型的市场信息时仍会把模型名照常显示出来，不会因为数据旧就整行空掉。
 *
 * <h3>与 useCustomAiModel 的关系</h3>
 * Verity 的实际取值逻辑是：
 * <pre>
 *   resolve(provider, preset, useCustomModel, customModel)
 *     → provider == OLLAMA || useCustomModel ? customModel : preset.getModel(provider)
 * </pre>
 * 也就是说<b>只有把 {@code useCustomAiModel} 设成 false</b>，预设才真的生效。
 * 我们以前只写 {@code aiModel} 不写这个开关，等于选了也不生效——这是这次一并修的 bug。
 */
public final class ModelPresets {

    private ModelPresets() {}

    /** 一档预设。 */
    public enum Tier {
        FAST,
        SMART;

        /**
         * 档位的显示名。
         *
         * <h3>为什么不把中文写进枚举常量</h3>
         * 枚举常量在<b>类加载时</b>构造，那时语言表可能还没就绪；
         * 而且写死了就没法随语言变。现在先查 {@code verityplus.tier.<常量名>}，
         * 查不到才退回常量名本身（{@code FAST} / {@code SMART}），
         * 保证任何情况下都不会显示成 {@code verityplus.tier.FAST}。
         *
         * @return 当前语言下的档位名
         */
        public String label() {
            return com.cb2495.verityplus.util.Lang.enumText("tier", name());
        }
    }

    /**
     * 某一档在某个提供商下对应的模型。
     *
     * @param id      要写进 {@code aiModel} 的标识
     * @param display 界面上给人看的名字；查不到收录时就是 {@code id} 本身
     */
    public record Preset(Tier tier, String id, String display) {}

    /**
     * Verity 各提供商的预设模型（对应 {@code AiModelPreset#getModel}）。
     * <p>查不到这个提供商时（例如 Ollama，Verity 那边会直接抛异常）返回空列表，
     * 由调用方退回「高级模式」或提示玩家手填。
     *
     * @param provider 提供商标识，例如 {@code OPENAI} / {@code GEMINI}
     * @param picked   第 1 步选的那一项的显示名（{@code DeepSeek} / {@code 智谱} / …）。
     *                 用来区分「同为 OPENAI，但其实是 DeepSeek 还是智谱」——
     *                 Verity 的 {@code AiProvider} 里没有这两家，它们都走 OPENAI，
     *                 光看 {@code provider} 无法分辨。
     */
    public static List<Preset> forProvider(String provider, String picked) {
        String fast = raw(Tier.FAST, provider, picked);
        String smart = raw(Tier.SMART, provider, picked);
        if (fast == null && smart == null) return List.of();

        List<Preset> out = new java.util.ArrayList<>(2);
        String keyPrefix = keyPrefix(provider, picked);
        if (fast != null) out.add(new Preset(Tier.FAST, fast, display(keyPrefix, fast)));
        if (smart != null) out.add(new Preset(Tier.SMART, smart, display(keyPrefix, smart)));
        return out;
    }

    /**
     * 这个提供商有没有内置预设。
     * <p>Ollama 没有：Verity 要求本地模型必须手填，预设表里对它直接抛异常。
     */
    public static boolean hasPresets(String provider, String picked) {
        return !forProvider(provider, picked).isEmpty();
    }

    /**
     * 模型信息表里该用哪个键前缀。
     * <p>DeepSeek 与智谱在 Verity 侧都是 {@code OPENAI}，但信息表里分了段：
     * 智谱的条目带 {@code 智谱/} 前缀，DeepSeek 的是裸键，其余提供商用自己的名字。
     * 所以只有「provider 是 OPENAI 且选的是智谱」才换成 {@code 智谱}。
     */
    private static String keyPrefix(String provider, String picked) {
        if ("OPENAI".equalsIgnoreCase(provider) && "智谱".equals(picked)) return "智谱";
        return provider == null ? "" : provider;
    }

    /** 把预设转成给人看的名字：优先用信息表里收录的「常见名称」。 */
    private static String display(String provider, String id) {
        AiModelInfo.Model info = AiModelInfo.lookup(provider, id);
        if (info != null && info.common() != null && !info.common().isBlank()) {
            return info.common();
        }
        return id;
    }

    /** 原始模型标识。 */
    private static String raw(Tier tier, String provider, String picked) {
        String p = provider == null ? "" : provider.toUpperCase(java.util.Locale.ROOT);

        // 「自定义」提供商没有预设：玩家自己填 Endpoint，我们既不知道对面是谁，
        // 也说不出哪两个模型标识才对应那台服务器。不给预设，界面就会落到高级模式。
        //
        // 这条必须放在下面的 OpenAI 分支之前：自定义走的是 OPENAI，
        // 不拦的话会被当成 OpenAI 官方，给出 gpt-5.4-* 这两个对不上任何东西的标识。
        if (Providers.CUSTOM_LABEL.equals(picked)) {
            return null;
        }

        // DeepSeek 与智谱走的是 OPENAI，但预设不能用 OpenAI 官方的那两档
        // （会调到 gpt-5.4-nano，和玩家选的提供商对不上）
        if ("OPENAI".equals(p)) {
            if ("DeepSeek".equals(picked)) {
                // V4.1 Flash 与 V4 Pro，标识已按用户确认固定
                return tier == Tier.FAST ? "deepseek-flash" : "deepseek-v4-pro";
            }
            if ("智谱".equals(picked)) {
                return tier == Tier.FAST ? "glm-4.7-flash" : "glm-5.3";
            }
        }

        if (tier == Tier.FAST) {
            return switch (p) {
                case "OPENAI" -> "gpt-5.4-nano";
                case "GEMINI" -> "gemini-3.5-flash-lite";
                case "GROQ", "OPENROUTER" -> "openai/gpt-oss-20b";
                case "MISTRAL" -> "ministral-3b-2512";
                default -> null;
            };
        }
        return switch (p) {
            case "OPENAI" -> "gpt-5.4-mini";
            case "GEMINI" -> "gemini-3.5-flash";
            case "GROQ", "OPENROUTER" -> "openai/gpt-oss-120b";
            case "MISTRAL" -> "mistral-small-2603";
            default -> null;
        };
    }

    /** 查这个模型标识的价格；查不到返回 {@code null}，界面显示「未知」。 */
    public static AiModelInfo.Price price(String provider, String id) {
        AiModelInfo.Model info = AiModelInfo.lookup(provider, id);
        return info == null ? null : info.price();
    }
}
