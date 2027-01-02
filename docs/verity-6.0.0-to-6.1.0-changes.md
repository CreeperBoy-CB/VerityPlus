# Verity JE 6.0.0 → 6.1.0 变更报告

- 对比对象：`verity-6.0.0.jar` 与 `verity-6.1.0.jar`
- 对比方式：用 CFR 0.152 分别反编译两个 jar 的 `varmite/verity` 源码后逐文件 diff；同时对比两个 jar 的条目、资源文件与内嵌依赖
- 生成时间：2027-01-02
- 说明：这是基于反编译源码的代码/资源差异分析，不是官方 changelog；反编译代码中的 lambda 编号与局部变量名可能和原版源码略有出入

## 一、总览

| 项目 | 6.0.0 | 6.1.0 |
|---|---:|---:|
| mods.toml 版本 | 6.0.0 | 6.1.0 |
| varmite/verity 反编译 Java 文件 | 113 | 119 |
| varmite/verity class 文件 | 161 | 174 |
| jar 总条目数 | 561 | 571 |
| jar 体积（约） | 245 MB | 174 MB |
| 修改的源码文件 | — | 29 个 |
| 新增 / 删除的源码文件 | — | 新增 7 个 / 删除 1 个 |
| LangChain4j 系列内嵌版本 | 1.18.x | 完全一致 |

**一句话概括**：6.1.0 主要是四块变化——AI 提示词与调用接口调整、变身排期从内存静态字段改为存档级数据、手电筒光照重做、配置界面重构；另外附带一批 TTS / 存档 / 物品 / 恶魔实体相关的修复与资源调整。

## 二、主要行为变化

### 1. AI 提示词与调用接口

- `AiAPI.getSystemPrompt` 的参数从
  `(ServerPlayer, VerityEntity, ServerLevel, long, float, boolean)`
  改为 `(long currentDay, float currentKarma, boolean demonLoose, String worldContext)`。
- `AiAPI.ask` 末尾新增 `String worldContext` 参数；`worldContext` 改由 `AiManager.queryAI` 在提交异步任务前调用 `PromptBuilder.buildWorldContext(player, verity, level)` 生成后再传入。
- `PromptBuilder.buildWorldContext` 的 Environment 行新增手电筒状态：`The player's flashlight is on`（`ModItems.isFlashlightOn(LivingEntity)` 新增了对应重载）。
- 自定义人格：
  - 新增 `PromptBuilder.customPersonality(String)`：`"normal"`（忽略大小写）视为没有自定义人格；
  - 新增 `PromptBuilder.overridePersonality(custom, storyMood)`：把自定义人格放进 `RELATIONSHIP`，并追加「这就是你、必须始终贯彻、不要退回中性助手」的强指令；剧情情绪仍会作为当前状态附在后面；
  - 模板新增 `{TRAITS}` 占位符，自定义人格存在时 traits 文本改为 "whatever the main personality implies."。
- 提示词模板 `prompts/verity.xml` 结构调整：
  - 固定的 `<date>`、`<current_karma>`、`<world_state>`、`<permanent_memory>` 被移到末尾新的 `<live_state>` 区块，目的是让前半部分可以被服务商缓存为稳定前缀；
  - `<permanent_memory>` 改为 `<permanent_memory_rules>`，实际记忆改由 `<live_state>` 中的 `{PERMANENT_MEMORIES}` 填充；
  - `<personality_traits>` 改为 `{TRAITS}` 占位符；
  - 删除了 `<example_cases>` 段落；
  - 其余 `{NAME}`、`{CUSTOM_PERSONALITY}`、`{RELATIONSHIP}`、`{EXPRESSIONS}`、`{FIRST_FACE}`、`{MESSAGE_LENGTH}`、`{KARMA}`、`{DEMON_LOOSE}`、`{WORLD_CONTEXT}`、`{PERMANENT_MEMORIES}`、`{current_formatted_date}` 均保留。
- 记忆注入：`PromptBuilder.buildMemoriesContext` 现在会跳过所有以 `last_logout_` 开头的键。
- 触发器调整：
  - 工具 `change_karma` / `increase_karma` / `decrease_karma` 成功后会触发 `KARMA_CHANGE_TRIGGER`；
  - `AiAPI.ask` 回复后会在服务器线程统一触发 Karma 相关与天数相关触发器（`currentDay >= 2` 触发 `THREE_DAYS_TRIGGER`，否则 `>= 1` 触发 `BAD_DAY_TRIGGER`）；
  - 玩家聊天时触发 `TALK_TRIGGER`。
- `AiProvider` 的 OpenAI 默认 URL 从 `https://api.openai.com` 改为 `https://api.openai.com/v1`。

### 2. 变身排期从内存状态改为存档级数据

- `WorldSpawnData` 新增两个持久化字段：
  - `public boolean transformFollowingDay`
  - `public long timeWillSpawn`
  并在 NBT 的读写中分别对应 `transformFollowingDay`、`timeWillSpawn`。
- `VerityState` 中移除 `timeWillSpawn` 与 `transformFollowingDay` 两个静态字段；同时把若干字段的初始化改为内联，并新增 `resetServerState()`（重置 `hasSpawned`、`verityEntity`、`HURT_COOLDOWN`、`followPlayer`、`idleChatTimer`、`lonelinessTimer`），在 `ServerStoppedEvent` 时调用。
- 使用点全部改为读存档数据：
  - `Tools.transform_next_day()` / `forgive()` 改为读写 `WorldSpawnData` 并调用 `setDirty()`；
  - `VerityEntity.tick` 的排期分支与 `transformIntoDemon` 的状态清理改为操作 `WorldSpawnData`。
- 影响：6.0.0 的变身排期只是 JVM 内存里的静态字段，重启即丢；6.1.0 会随存档保存，并且每个存档独立。
- `VeritySpawnScheduler` 新增 `clear()`，在服务器停止事件中清空调度表。

### 3. 手电筒渲染重做

- **删除** `event/FlashlightServerLogic.java`（约 156 行）：旧的服务器端手电筒逻辑会沿光束计算位置、在服务端放置 `verity:flashlight_light` 光源方块并在玩家下线/离开时清理。新版本中 `FLASHLIGHT_LIGHT` 方块仍注册，但源码里已没有放置它的调用点。
- **新增客户端渲染器 `client/FlashlightRenderer.java`（639 行）**：
  - 注册并执行自定义手电筒着色器（`assets/verity/shaders/core/flashlight.json/.vsh/.fsh`）；
  - 有光锥角度（约 27°）、1024 阴影贴图、区块几何体与实体受光收集逻辑；
  - 仅在存在可用着色器时启用（`isAvailable()`）。
- **新增 `client/ShaderPacks.java`**：通过反射检测 Iris/Oculus 与 OptiFine 是否正在使用光影包；手电筒渲染会按结果选择不同的渲染阶段 / 是否启用（OptiFine 光影下不可用，Oculus 下使用不同的 RenderLevelStage）。
- **重写 `client/DynamicLightManager.java`**（+195 / -7）：
  - 光束改为带遮挡检测的射线（`ClipContext`，最远 25 格，扩散角约 24°）；
  - 保存每个方向的射线长度用于计算光斑；
  - 新增 `lightAt` / `chunkLightAt` / `brighten` 等接口，供光照 Mixin 使用；
  - 当 `FlashlightRenderer` 不可用时回退到按区块（section）更新光照；
  - `ModClientEvents` 中原本几百行的光束更新逻辑被替换成一行 `DynamicLightManager.update(Minecraft, renderTickTime)`。
- **新增 4 个与光照相关的客户端 Mixin**（总计 5 个新增 client mixin，另 1 个是配置项隐藏）：
  - `ClientLevelMixin`：方块更新（`sendBlockUpdated` / `setBlocksDirty`）时通知手电筒渲染器刷新缓存区块；
  - `EntityRendererMixin`：实体打包光照坐标（`getPackedLightCoords`）叠加手电筒亮度；
  - `LevelRendererMixin`：方块光照颜色（`getLightColor`）叠加手电筒亮度；世界重载（`allChanged`）时清空手电筒缓存；
  - `WorldSliceMixin`：Sodium 的 `WorldSlice` 亮度读取的兼容注入；
  - 同时 `verity.mixins.json` 的 client 列表从 2 个增加到 7 个（新增 `ClientLevelMixin`、`EntityRendererMixin`、`LevelRendererMixin`、`OptionEntryMixin`、`WorldSliceMixin`）。
- `FlashlightLightBlock`：新增含水状态的刻调度（`tick` 恢复流体），并调整了方块属性；`ModItems` 新增 `isFlashlightOn(LivingEntity)` 与 `isFlashlightOn(ItemStack)` 两个工具方法。

### 4. 配置界面重构

- `VerityConfig.java` **没有变化**：没有新增/删除 Forge 配置字段，配置键保持兼容。
- `VerityConfigUI.java` 大改（+168 / -69）：
  - 从旧的 `General` / `AI Settings` 结构重构为 **Character / AI Settings / Voice / World** 四个分类；
  - 引入 `SHOWN_WHEN` + `showIf(...)` 机制，按提供方、语音引擎、TTS 开关、语音识别等当前值动态显示/隐藏选项；
  - 新增 `VerityConfigUI.isHidden(Option)`，配合新增的 `OptionEntryMixin`（注入 YACL 的 `OptionListWidget$OptionEntry.isViewable`）在界面层隐藏不应显示的项；
  - 重构了 Ollama 模型检测/列表、自定义模型与预设分支、语音引擎选项、说明文案等；
  - 颜色滑块的 0 值显示从 `0 (Default)` 改为 `Original`；`VerityPreviewTexture.applyHue` 与 `Mth.hsvToRgb` 的用法保留。
- 该 Mixin 与手电筒无关，属于配置界面条件显示功能。

### 5. 其它功能与修复

- **聊天/记忆落盘更安全**：`ChatMemoryStorage.save()` 与 `VerityMemoryStore.save()` 改为 `synchronized`，先写 `*.tmp` 再 `Files.move(..., ATOMIC_MOVE)` 替换，降低写一半导致 JSON 损坏的风险。
- **TTS 相关修复**：
  - `sanitizeTranscript` 会先去掉 `[...]`、`(...)`、`*...*` 形式的舞台说明/括号内容，并过滤掉不含任何字母数字的文本；
  - `transcribeAudio` 增加最小音频长度判断（不足 0.1 秒直接返回空）；
  - Sherpa 识别器防止重复加载（`sherpaRecognizer` 改为 volatile，并增加 `sherpaLoading` 标记）；
  - 音量设置值钳制到 `volControl` 的 min/max 范围内，避免越界。
- **掉落物品按最大堆叠拆分**：`LLMUtility.drop_item` 在数量超过该物品最大堆叠时循环拆成多份 ItemEntity。
- **弃离追踪**：
  - `VerityAbandonmentTracker` 的好感度来源从玩家 NBT `"VerityKarma"` 改为 `WorldSpawnData.verityKarma`；
  - 语音阈值改为 `>= 14.0f` / `>= 7.0f`（原 `>= 10` / `>= 0`）；
  - 对话前缀改用自定义 Verity 名称；查找附近 Verity 改为按 `VerityEntity` 类型查找；
  - 返回时新增了播放弃离声音的调用。
- **右侧双击箱子**：`ChestCloseHandler` 现在支持 `CompoundContainer`（大箱子），会搜索周围 13×13×13 范围找到包含该槽位的方块实体位置，再调度 Verity 出生；修复 Verity 物品放在大箱子里关闭时找不到箱子位置的问题。
- **Verity 物品与 NBT**：
  - 拿回物品、从地上捡起、被弹回背包等流程改为保留原 ItemStack 的 NBT（变体、名称等不再丢失）；
  - 投掷/收回时保存的 NBT 会重新应用到新生成的 Verity 实体；生成/恢复时写入 owner UUID；
  - 背包放不下时改为掉落在玩家脚边。
- **`RecoverVerityCommand`**：恢复前会检查玩家背包是否已有 Verity；`clear_history` 与 `trigger_random` 子命令增加权限等级 2 要求；`trigger_random` 在实体不存在时给出提示。
- **ModEvents**：
  - 服务器停止时清理 pending/active 任务、同步 Karma 缓存、重置 `VerityState` 与出生调度；
  - 被方块压住/窒息时不再调用 AI 查询，播放随机英文台词（"I can't breathe in here" 等）并走 TTS；
  - 野生动物/村民的击杀改为延迟 1 tick 的调度执行，并合并条件判断；
  - 空闲聊天定时器从 `2400 + rand(2400)` 改为 `4800 + rand(4800)`（约翻倍）；
  - 拾取 Verity 物品时不再发送停止音乐唱片的网络包。
- **恶魔与渲染**：
  - `VerityDemonEntity` 把强制加载的区块（`lastForcedChunk`）持久化到 NBT 的 `ForcedChunk` 并在读取时恢复；
  - 恶魔目标死亡、消失、旁观/创造模式玩家时退出狩猎状态并清除目标；
  - `VerityDemonRenderer` 的顶点改为手动应用 pose/normal 变换（`position.transformPosition` / `normal.transform`）后再写入 buffer；
  - `DemonStareAndBreakGoal` 在相关重置点清空 `hasTriggeredTransformation` 与 `delayTicks`；
  - `SphereRenderHelper` 的 Y 偏移改为 `0.25 * stretchY`，去掉原来的 +0.5/-0.25 两段偏移；
  - `VerityVisuals.onComputeFogColor` 增加 FogType 与夜视/失明效果判断，减少错误改雾色。
- **开场视频**：`IntroVideoScreen` 的帧路径由 `frame_%04d.png` 改为 `.jpg`。

## 三、资源与依赖变化

### 1. 新增 / 删除的资源

- 新增：`assets/verity/shaders/core/flashlight.fsh`、`flashlight.json`、`flashlight.vsh`（手电筒着色器）。
- 删除音乐唱片相关内容：
  - `assets/verity/models/item/verity_disc.json`
  - `assets/verity/models/item/verity_edit_disc.json`
  - `data/minecraft/tags/items/music_discs.json`
  - `assets/verity/sounds.json` 中的 `verity_disc` 与 `verity_edit_disc` 条目。
- 开场视频帧：`assets/verity/textures/intro/` 下 248 帧由 PNG 全部换成 JPG（条目数仍为 249，含 1 个非帧文件）。
- 发生内容变化的资源：
  - `assets/verity/animations/entity/box.animation.json`、`verity_demon.animation.json`
  - `assets/verity/geo/entity/box.geo.json`、`verity_demon.geo.json`
  - `assets/verity/meshes/entity/verity_demon.json`（约 3.65 MB → 3.50 MB）
  - `assets/verity/models/item/flashlight.json`、`verity_item.json`
  - `assets/verity/tts/piper.zip`（约 67.5 MB → 59.1 MB）
  - `prompts/verity.xml`（见上文）
  - `verity.mixins.json`、`verity.refmap.json`
- **内容未变、仅换行符/格式变化**（逐字节不同但去掉 CRLF 归一化后完全一致）：
  - `assets/verity/lang/en_us.json`（所有语言键内容相同，键数相同）
  - `data/verity/advancements/verity/*.json`
  - `data/verity/worldgen/` 下各 JSON
  - 也就是说 6.1.0 没有增删这些数据文件中的实际条目。

### 2. 内嵌依赖（META-INF/jarjar）

- 移除：`javax.annotation-api-1.3.2.jar`、`jtokkit-1.1.0.jar`、`opennlp-tools-2.5.9.jar`、`protobuf-java-3.25.5.jar`。
- 新增：`sherpa-onnx-native-lib-osx-aarch64-v1.13.3.jar`（macOS ARM 原生库）。
- 其余 LangChain4j / Jackson / Jackson 等版本不变。
- `META-INF/mods.toml` 只改了 `version="6.0.0"` → `version="6.1.0"`；`MANIFEST.MF` 只把 `Implementation-Version` 从 `6.0.0` 改成 `6.1.0`（其余行的内容与长度不变）。

## 四、对我们 VerityPlus 的影响（已同步适配）

1. **变身排期字段搬迁**：`ToolsSummonGuardMixin` 与 `CalmTransformationGuardMixin` 改为读写 `WorldSpawnData.transformFollowingDay` / `timeWillSpawn` 并 `setDirty()`；感化拦截改挂到 `transformIntoDemon` 的 HEAD，直接返回 `false`（原来的 `ServerLevel.m_46468_()` 注入点已不再位于触发判断之前）。
2. **AI 接口签名变化**：
   - `AiApiPromptMixin` 的 `getSystemPrompt` 返回替换描述符改为 `(JFZLjava/lang/String;)Ljava/lang/String;`；
   - 在 `AiAPI.ask` 的 HEAD 注入捕获玩家名与世界，存进新增的 `prompt/AiCallContext`（ThreadLocal），供提示词替换与人格 Mixin 使用；
   - `AiApiPersonalityMixin` 的 `@ModifyVariable` 改为 `index = 0`，处理器签名改为 `(long, long, float, boolean, String)`，世界从 `AiCallContext` 获取。
3. **自检更新**：`MixinSelfCheck` 检查 `getSystemPrompt` 参数个数改为 4，并新增 `ask`（7 个参数）的检查。
4. **依赖声明**：`mods.toml` 的 Verity 版本范围改为 `[6.1.0,)`；`build.gradle` 的编译 jar 改为 `verity-6.1.0.jar`；README 与工具文档同步。
5. **未受影响的注入点**（已逐项核对）：`AiManager.lambda$queryAI$7`、`AudioHudRenderer.onRenderOverlay`、`MinecraftChatMemoryStore.updateMessages`、`ModEvents.onDeath/onServerTick/setAndSyncKarma/updateAndSyncKarma`、`Tools.transform_next_day/add_to_memory/remove_from_memory`、`VerityEntity.m_8119_` 及昼夜循环的 `m_46246_` ordinal 顺序等仍存在且签名一致。
6. **提示词模板兼容**：`prompts/verity.xml` 的 `{WORLD_CONTEXT}` / `{PERMANENT_MEMORIES}` 虽然移动到了 `<live_state>`，但运行时栅栏标记（`=== SENSORY PERCEPTION...`、`=== ESTABLISHED MEMORIES...`）与我们的 `PromptAssembler` 锚点仍在；构建后的启动测试也确认 Mixin 注入通过。

## 五、核查方法与限制

- 6.0.0 与 6.1.0 均用同一 CFR 0.152 反编译后做源码级 diff；这能准确看出类、方法、字段与大部分逻辑变化，但反编译结果不是官方原始源码。
- 没有官方 changelog 对照，因此本报告按“代码实际变化”归纳，不推断作者意图；从旧版到新版的存档兼容性只就代码可见部分说明。
- 未逐一反汇编所有方法体；对资源差异只做了条目/大小/内容（含换行归一化）比较。
