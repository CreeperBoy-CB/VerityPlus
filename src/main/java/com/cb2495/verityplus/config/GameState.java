package com.cb2495.verityplus.config;

import com.cb2495.verityplus.util.ConfigIO;
import com.cb2495.verityplus.util.Log;

import net.minecraft.client.Minecraft;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * 玩家的引导流程状态，存于 {@code .cache/verity_plus/game_state}。
 *
 * <h3>为什么单独一个文件</h3>
 * 这个状态<b>不属于配置</b>：它不是玩家能改的选项，玩家也不该在
 * {@code config/} 里看到它。{@code .cache/} 是「玩家不会去翻」的地方，
 * 同时它又必须跨启动保存，所以不能放内存里。
 *
 * <h3>状态与页面的对应</h3>
 * 引导一共五页，状态直接沿用两端的既有名字：
 * <table border="1">
 *   <caption>页面与状态</caption>
 *   <tr><th>页面</th><th>状态</th><th>下次启动</th></tr>
 *   <tr><td>欢迎页</td><td>{@code first_launch}</td><td>直接重新进欢迎页</td></tr>
 *   <tr><td>第 1~3 步</td><td>{@code guide_step_N}</td><td>问「是否继续」</td></tr>
 *   <tr><td>结束页</td><td>{@code normal}</td><td>不再弹</td></tr>
 * </table>
 *
 * <p>欢迎页用 {@code first_launch}：这时玩家还没动过任何东西，
 * 下次直接重进欢迎页即可，不需要打断他问「是否继续」。
 * <p>结束页用 {@code normal}：走到这里就等于配置完成，之后不再打扰。
 *
 * <h3>文件格式</h3>
 * <pre>
 * state=guide_step_3
 * launches=7
 * </pre>
 * 用 {@code key=value} 而不是 TOML：里面没有段落、没有嵌套，
 * 人工查看时一眼能读完，出错时手改也能救回来。
 *
 * <h3>「有效启动」的口径</h3>
 * {@code launches} 记的是<b>有效启动</b>（valid launch）：在存档里实打实玩了
 * 一段时间才算一次，挂在主菜单、看开场动画、在存档里按 Esc 暂停都不算。
 * 计时与发放<b>完全在后台</b>，由 {@code client/PlaytimeTimer} 负责，
 * 本类只负责「加一」和持久化。
 *
 * <p><b>这个数字没有任何界面在显示</b>，也不给玩家看：它只在状态文件里，
 * 需要时用文本编辑器打开 {@code .cache/verity_plus/game_state} 或看日志。
 * 早先做过「/vc playtime 指令」和「主界面左下角计时标签」两套展示，都删掉了——
 * 玩家不需要在游戏里盯着它，它只用来统计「有多少次是真正玩过的」。
 *
 * <h3>为什么不在启动时加一</h3>
 * 早先是「每启动一次 +1」，于是反复开关游戏就能把数字刷上去，
 * 那个数字代表不了「真的玩过」。改成按游玩时长判定之后，
 * 还能顺带救回一拨<b>启动了但因为别的原因没进存档</b>的会话。
 *
 * <h3>旧版本留下的数字</h3>
 * 旧口径下的 {@code launches} 既含「真玩过的」也含「启动一下就关的」，
 * 文件里<b>没有任何信息</b>能区分这两者，所以<b>原样保留，不做换算</b>，
 * 之后照新口径继续累加。
 */
public final class GameState {

    private GameState() {}

    /** 状态文件相对游戏目录的位置。 */
    private static final String DIR = ".cache/verity_plus";
    private static final String FILE_NAME = "game_state";

    private static final String KEY_STATE = "state";
    private static final String KEY_LAUNCHES = "launches";
    /** 已经播报过的里程碑（逗号分隔）；缺失表示还没有里程碑功能。 */
    private static final String KEY_MILESTONES = "milestones";
    /** 正式步骤的步数（不含欢迎页与结束页）。 */
    public static final int STEPS = 3;

    /**
     * 有效启动次数达到这些值时，在聊天栏说一句。
     * <p><b>只能追加，不能改小已存在的值</b>：玩家已经跨过去的里程碑
     * 会记进状态文件，改小不会让旧玩家重新收到一遍；
     * 真要重播，只能让玩家自己删掉状态文件里那一行。
     */
    public static final int[] MILESTONES = {5, 10, 20, 100, 500};

    /** 状态串：欢迎页 / 首次启动。 */
    private static final String NAME_FIRST_LAUNCH = "first_launch";
    /** 状态串前缀：正式步骤。 */
    private static final String NAME_STEP_PREFIX = "guide_step_";
    /** 状态串：结束页 / 已完成。 */
    private static final String NAME_NORMAL = "normal";

    /** 玩家的引导状态。 */
    public enum State {
        /**
         * 还没开始配置：文件不存在，或停在欢迎页。
         * <p>两者行为一致——都要弹引导，但都不问「是否继续」。
         */
        FIRST_LAUNCH,
        /** 配置到一半（第 1~3 步之一），续做时要先问玩家「是否继续」。 */
        GUIDE_PENDING,
        /** 配置已完成（停在结束页），之后不再弹任何引导界面。 */
        NORMAL
    }

    private static Path stateFile() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve(DIR).resolve(FILE_NAME);
    }

    // ---------- 内存缓存 ----------
    // 启动时读一次，之后都走内存。界面的 init() 会被窗口缩放反复调用，
    // 每帧读盘既没必要也可能读到写了一半的文件。

    private static volatile State state = null;
    /** {@link State#GUIDE_PENDING} 时表示第几步；其它状态无意义。 */
    private static volatile int step = 1;
    /** 有效启动次数（见类注释的口径）。 */
    private static volatile int launches = 0;
    /**
     * 已经播报过的里程碑次数。
     * <p>存下来而不是每次按「当前次数 >= 5」重新判断：那样玩家每次启动都会
     * 被同一句「你已经启动 5 次了」糊一脸。这里记的是<b>说过哪些</b>。
     */
    private static volatile java.util.Set<Integer> milepostsSeen = new java.util.HashSet<>();
    /** 本次进程已经发放过有效启动：同一进程只加一次。 */
    private static boolean grantedThisSession = false;

    /**
     * 启动时调用一次：文件不存在就创建（状态 = 首次启动），存在就载入。
     * <p><b>这里不再给有效启动加一</b>——那由游玩时长决定，
     * 见类注释的「为什么不在启动时加一」。
     * <p>必须在任何界面可能读状态之前调用，通常是 {@code FMLClientSetupEvent}
     * 的 {@code enqueueWork} 里、配置初始化旁边。
     */
    public static void loadOrCreate() {
        Path file = stateFile();
        boolean created = false;
        try {
            if (Files.exists(file)) {
                readFromDisk(file);
            } else {
                resetInMemory();
                created = true;
            }
        } catch (Exception e) {
            // 文件损坏或读不动：当作首次启动处理。
            // 宁可多弹一次引导，也不要因为一个状态文件把玩家挡在流程之外。
            Log.warn("读取引导状态失败，按首次启动处理: " + e);
            resetInMemory();
            created = true;
        }

        Log.info("引导状态: " + describe() + "，有效启动: " + launches
                + (created ? "（首次创建）" : ""));

        writeAsync();
    }

    /** 当前状态；尚未 {@link #loadOrCreate()} 时按首次启动处理。 */
    public static State state() {
        State current = state;
        return current == null ? State.FIRST_LAUNCH : current;
    }

    /** 当前是第几步（1..{@link #STEPS}）；不在中间步骤时返回 1。 */
    public static int step() {
        return clampStep(step);
    }

    /**
     * 发放一次有效启动：计数加一并立刻写盘。
     *
     * <p><b>同一进程只生效一次</b>：唯一的调用点是
     * {@code PlaytimeTimer} 计时满一分钟那一刻，这个闸门用来兜底，
     * 保证一场游戏最多只记一次。
     *
     * <p>写盘与 {@link #loadOrCreate()} 用的是同一条 {@code VerityPlus-IO} 线程，
     * 顺序有保证；先改内存再排队写。
     *
     * @return 加一之后的次数；本次已经加过则返回 {@code 0}
     */
    public static int grantLaunch() {
        if (grantedThisSession) return 0;
        grantedThisSession = true;
        launches = launches + 1;
        Log.info("[Playtime] VALID_LAUNCH_GRANTED | LAUNCHES=" + launches);
        writeAsync();
        return launches;
    }

    /** 有效启动次数（只读）。 */
    public static int launches() {
        return launches;
    }

    /**
     * 本次启动后<b>新跨过</b>的里程碑次数，按从小到大排列。
     * <p>不推进状态：真正写盘由 {@link #markMilestonesSeen(java.util.Collection)} 负责，
     * 两者分开是为了「消息发出去了再记账」——发不出去（比如当时不在存档里、
     * 聊天栏不可用）时就不该记账，下次还有机会补上。
     *
     * @return 还没播报过、且当前次数已达标的里程碑；没有就是空表
     */
    public static java.util.List<Integer> pendingMilestones() {
        java.util.List<Integer> pending = new java.util.ArrayList<>();
        for (int mark : MILESTONES) {
            if (launches >= mark && !milepostsSeen.contains(mark)) {
                pending.add(mark);
            }
        }
        return pending;
    }

    /** 记下这些里程碑已经播报过，并写盘。 */
    public static void markMilestonesSeen(java.util.Collection<Integer> marks) {
        if (marks.isEmpty()) return;
        if (milepostsSeen.addAll(marks)) {
            writeAsync();
        }
    }

    /** 是否应该显示引导界面：还没完成（首次启动 / 停在欢迎页 / 做到一半）。 */
    public static boolean needsGuide() {
        return state() != State.NORMAL;
    }

    /**
     * 是否应该先问玩家「上次的配置未完成，是否继续」。
     * <p>只有停在第 1~3 步时才问。首次启动与停留欢迎页都直接重进欢迎页——
     * 玩家在欢迎页还没动过任何东西，没必要打断他。
     */
    public static boolean needsResumePrompt() {
        return state() == State.GUIDE_PENDING;
    }

    /** 当前是否停在欢迎页（状态为首次启动）。 */
    public static boolean atStartPage() {
        return state() == State.FIRST_LAUNCH;
    }

    /** 当前是否停在结束页（状态为已完成）。 */
    public static boolean atFinishPage() {
        return state() == State.NORMAL;
    }

    // ---------- 状态迁移 ----------

    /**
     * 进入欢迎页：状态记作 {@code first_launch}。
     * <p>等价于「还没真正开始配置」，所以下次启动直接重进欢迎页。
     */
    public static void enterStart() {
        state = State.FIRST_LAUNCH;
        step = 1;
        writeAsync();
    }

    /** 进入第 {@code step} 步（1 起算），状态记作 {@code guide_step_N}。 */
    public static void enterStep(int newStep) {
        state = State.GUIDE_PENDING;
        step = clampStep(newStep);
        writeAsync();
    }

    /**
     * 进入结束页：状态记作 {@code normal}。
     * <p>走到结束页就等于配置完成，玩家在这里关游戏也不会被再问一次。
     */
    public static void enterFinish() {
        state = State.NORMAL;
        writeAsync();
    }

    /** 引导完成（等同 {@link #enterFinish()}，保留给流程收尾调用）。 */
    public static void finishGuide() {
        enterFinish();
    }

    /**
     * 把内存里的状态重置为首次启动（不写盘）。
     * <p><b>不碰 {@link #launches}</b>：有效启动是累计值，重置引导流程不该把它清零，
     * 否则玩家从配置界面点一次「重新引导」就丢掉全部记录。
     */
    private static void resetInMemory() {
        state = State.FIRST_LAUNCH;
        step = 1;
        // 不重置 launches / milepostsSeen / grantedThisSession：前两个是累计信息，
        // 后者是「本次进程发过没有」，都与引导状态无关
    }

    /**
     * 把状态文件的 {@code state=} 行读出来。
     * <p>格式不认识时按首次启动处理，见 {@link #loadOrCreate()} 的说明。
     */
    private static void readFromDisk(Path file) throws Exception {
        List<String> lines = Files.readAllLines(file);
        State parsedState = null;
        int parsedStep = 1;
        int parsedLaunches = 0;
        java.util.Set<Integer> parsedSeen = null;

        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;

            int eq = trimmed.indexOf('=');
            if (eq <= 0) continue;
            String key = trimmed.substring(0, eq).trim();
            String value = trimmed.substring(eq + 1).trim();

            if (KEY_STATE.equals(key)) {
                if (NAME_FIRST_LAUNCH.equals(value)) {
                    parsedState = State.FIRST_LAUNCH;
                    parsedStep = 1;
                } else if (value.startsWith(NAME_STEP_PREFIX)) {
                    parsedState = State.GUIDE_PENDING;
                    parsedStep = clampStep(parseStep(value));
                } else if (NAME_NORMAL.equals(value)) {
                    parsedState = State.NORMAL;
                }
                // 其它值一律不认识，parsedState 保持 null，下面按首次启动处理
            } else if (KEY_LAUNCHES.equals(key)) {
                try {
                    parsedLaunches = Integer.parseInt(value);
                } catch (NumberFormatException ignored) {
                    // 计数坏了不该影响流程，归零重算
                    parsedLaunches = 0;
                }
            } else if (KEY_MILESTONES.equals(key)) {
                // 格式是逗号分隔的次数；认不出来的项跳过，不让一个坏值挡住整行
                parsedSeen = new java.util.HashSet<>();
                for (String part : value.split(",")) {
                    try {
                        parsedSeen.add(Integer.parseInt(part.trim()));
                    } catch (NumberFormatException ignored) {
                        // 坏项忽略
                    }
                }
            }
            // 旧版本留下的 demon_ending 一行不认识就直接忽略：那个状态已经
            // 挪进存档（VerityPlusWorldData），全局文件里不再需要它
            // 旧版本留下的 legacy_launches 一行不认识就直接忽略：
            // 那个数只在界面上用来提醒「偏大」，界面删了也就不需要它了，
            // 留着这一行不影响解析，下次写盘时自然会消失
        }

        if (parsedState == null) {
            Log.warn("引导状态文件内容无法识别，按首次启动处理: " + file);
            resetInMemory();
            return;
        }

        state = parsedState;
        step = parsedStep;
        // 旧口径的数字原样保留：文件里分不出「真玩过的」和「启动一下就关的」，
        // 换算成什么都不比原样更准
        launches = Math.max(0, parsedLaunches);

        if (parsedSeen == null) {
            // 老文件没有这一行：把「已经达到的」全部记成说过，避免升级后连播一串。
            // 玩家早就过了 5/10 次，弹「你已经启动 5 次了」只会显得系统不认识他。
            milepostsSeen = new java.util.HashSet<>();
            for (int mark : MILESTONES) {
                if (launches >= mark) milepostsSeen.add(mark);
            }
            Log.info("[Playtime] MILESTONES_BACKFILLED | SEEN=" + milepostsSeen);
            // 补写一次，让这一行落进文件，下次就不用再推
            writeAsync();
        } else {
            milepostsSeen = parsedSeen;
        }
    }

    /** {@code guide_step_3} 里的 {@code 3}；解析失败按第 1 步。 */
    private static int parseStep(String raw) {
        try {
            return Integer.parseInt(raw.substring(NAME_STEP_PREFIX.length()));
        } catch (NumberFormatException | StringIndexOutOfBoundsException e) {
            return 1;
        }
    }

    /** 把步数夹到合法范围；文件被手改成 0 或 99 也不会让界面找不到内容。 */
    private static int clampStep(int value) {
        if (value < 1) return 1;
        if (value > STEPS) return STEPS;
        return value;
    }

    /** 供日志用的状态描述，中间步骤带上步号。 */
    private static String describe() {
        return state() == State.GUIDE_PENDING ? state + "（第 " + step + " 步）" : String.valueOf(state());
    }

    private static String stateValue() {
        State current = state();
        if (current == State.NORMAL) return NAME_NORMAL;
        if (current == State.FIRST_LAUNCH) return NAME_FIRST_LAUNCH;
        return NAME_STEP_PREFIX + step;
    }

    // ---------- 磁盘写入 ----------

    /** 后台线程写盘，渲染线程不碰磁盘。 */
    private static void writeAsync() {
        // 先把要写的值抓成快照：写盘时状态可能又被改了，
        // 直接读静态字段会写出一个混合了新旧值的文件
        String stateText = stateValue();
        int launchesText = launches;
        String milestonesText = milestonesValue();
        ConfigIO.run(() -> writeToDisk(stateText, launchesText, milestonesText));
    }

    /** 已经播报过的里程碑，按从小到大拼成逗号分隔的一行。 */
    private static String milestonesValue() {
        StringBuilder sb = new StringBuilder();
        for (int mark : MILESTONES) {
            if (!milepostsSeen.contains(mark)) continue;
            if (sb.length() > 0) sb.append(',');
            sb.append(mark);
        }
        return sb.toString();
    }

    private static void writeToDisk(String stateText, int launchesText, String milestonesText) {
        Path file = stateFile();
        try {
            Files.createDirectories(file.getParent());
        } catch (Exception e) {
            Log.error("创建状态目录失败: " + file.getParent() + " -> " + e);
            return;
        }
        List<String> lines = List.of(
                "# Verity Plus 引导状态。删掉本文件即可重置为「首次启动」。",
                "# state 取值:",
                "#   first_launch       欢迎页（或从未开始），下次直接重进欢迎页",
                "#   guide_step_1.." + STEPS + "    第 1~" + STEPS + " 步，下次启动会问「是否继续」",
                "#   normal             结束页 / 已完成，不再弹出",
                "# launches 是「有效启动」：在存档里游玩满 1 分钟才算一次，",
                "# 主菜单、开场动画、暂停游戏的时间都不计入。可以直接手改。",
                "# milestones 是已经播报过的启动里程碑，删掉对应数字即可让它再播一次。",
                KEY_STATE + "=" + stateText,
                KEY_LAUNCHES + "=" + launchesText,
                KEY_MILESTONES + "=" + milestonesText);
        ConfigFileUtils.writeLines(file, lines);
    }

    /** 调试用：把状态重置回首次启动。 */
    public static void reset() {
        resetInMemory();
        writeAsync();
    }
}
