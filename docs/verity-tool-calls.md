# Verity 原有 Tool Call 清单（注解与介绍）

- 来源：`something about verityje/VerityJE/java/varmite/verity/entity/llm/actions/Tools.java`（Verity JE 6.0.0）
- 共 **19 个** `@Tool` 方法。本文只整理 Verity 原版工具，不包含 `feature/tool-call-probe` 分支上的临时探针 `verityplus_tool_probe`。

## 一、Tool Call 是怎么接起来的

Verity 在 `AiAPI.ask(...)`（`entity/llm/AiAPI.java`）里构建 AI 服务：

1. `new Tools()`，把 `player` / `level` / `server` 三个字段填好；
2. 把工具对象交给 LangChain4j：`services.tools(new Object[]{tools})`；
3. LangChain4j 扫描对象里的 `@Tool` 方法，生成工具规格（名字、介绍、参数），并负责执行与回传结果。

**注解标签：**

| 标签 | 作用 |
|---|---|
| `@Tool(value = {"..."})` | 标记一个方法可以被 AI 调用；`value` 就是给模型看的工具介绍 |
| `@P(name = "...", description = "...", defaultValue = "...")` | 描述一个参数；不写 `defaultValue` 的参数视为必填 |

**要点：**

- 原版 19 个工具都没有写 `@Tool(name = ...)`，因此 **工具名 = Java 方法名**。
- 每个有参数的工具方法，参数上都写了 `@P`；没有参数的工具没有 `@P`。
- 所有工具的实际逻辑都包在 `serverCall(...)` 里：切到服务端主线程执行，等待最多 10 秒；返回值（或异常）会作为工具结果文本交还给模型。
- 返回值类型有 `Float`、`String`、`List<String>`，模型侧看到的都是工具结果的文本形式。
- 当使用的 Ollama 模型不支持 tools 时，Verity 不会注册工具，并在系统提示里追加「You have no tools in this session...」。

## 二、总览

| # | 工具名（方法名） | 参数 | 一句话说明 | 源码行 |
|---:|---|---|---|---:|
| 1 | `get_karma` | 无 | 读取当前 Karma（0–20） | 113 |
| 2 | `change_karma` | `new_karma: int` | 把 Karma 设为指定值 | 118 |
| 3 | `increase_karma` | 无 | Karma +1 | 127 |
| 4 | `decrease_karma` | 无 | Karma -1 | 135 |
| 5 | `blast_monsters` | 无 | 击退玩家 8 格内所有敌对怪物 | 143 |
| 6 | `place_torch` | 无 | 在玩家脚下放一支火把 | 165 |
| 7 | `give_item` | `item_id: String`，`count: int`（默认 1） | 把物品掉落在玩家脚下 | 181 |
| 8 | `get_nearest_ore_location` | `ore: String` | 查找 32 格内最近的矿石坐标 | 187 |
| 9 | `get_nearest_village` | 无 | 查找最近的村庄坐标 | 201 |
| 10 | `get_nearest_nether_fortress` | 无 | 查找最近的下界要塞坐标 | 215 |
| 11 | `teleport_to_player` | 无 | 把身体收回玩家背包 | 220 |
| 12 | `start_following` | 无 | 让身体跟随玩家 | 239 |
| 13 | `stop_following` | 无 | 让身体停在原地 | 247 |
| 14 | `add_to_memory` | `key: String`，`content: String` | 写入一条永久记忆 | 255 |
| 15 | `remove_from_memory` | `key: String` | 删除一条永久记忆 | 263 |
| 16 | `transform_next_day` | 无 | 安排下一天变身 demon | 271 |
| 17 | `forgive` | 无 | 取消已安排的变身 | 286 |
| 18 | `transform_to_normal` | 无 | 收回附近散落的 demon 形态 | 301 |
| 19 | `get_player_mods` | 无 | 列出已安装模组的 id | 314 |

## 三、逐个工具

### 1. `get_karma`

- **标签**：`@Tool(value={"Read the current karma (relationship score from 0 to 20)."})`
- **介绍（原文）**：Read the current karma (relationship score from 0 to 20).
- **参数**：无
- **返回**：`Float`
- **行为**：读取 `WorldSpawnData` 的 `verityKarma` 并返回。

### 2. `change_karma`

- **标签**：`@Tool(value={"Set karma to an exact value. Only for huge relationship changes; for normal kindness or rudeness use increase_karma or decrease_karma."})`
- **介绍（原文）**：Set karma to an exact value. Only for huge relationship changes; for normal kindness or rudeness use increase_karma or decrease_karma.
- **参数**：
  - `new_karma`（`int`）：New karma value, 0 to 20（必填）
- **返回**：`String`
- **行为**：把 `new_karma` 限制到 0–20，调用 `ModEvents.setAndSyncKarma` 写入，返回 `Updated karma to <值>`。

### 3. `increase_karma`

- **标签**：`@Tool(value={"Raise karma by 1. Use when the player is genuinely kind, thankful or spends time with you."})`
- **介绍（原文）**：Raise karma by 1. Use when the player is genuinely kind, thankful or spends time with you.
- **参数**：无
- **返回**：`String`
- **行为**：`ModEvents.updateAndSyncKarma(level, 1.0f)`，返回 `Increased karma`。

### 4. `decrease_karma`

- **标签**：`@Tool(value={"Lower karma by 1. Use when the player insults, hurts, ignores or abandons you."})`
- **介绍（原文）**：Lower karma by 1. Use when the player insults, hurts, ignores or abandons you.
- **参数**：无
- **返回**：`String`
- **行为**：`ModEvents.updateAndSyncKarma(level, -1.0f)`，返回 `Decreased karma`。

### 5. `blast_monsters`

- **标签**：`@Tool(value={"Knock back every hostile monster within 8 blocks of the player. Use when the player is attacked or asks for protection."})`
- **介绍（原文）**：Knock back every hostile monster within 8 blocks of the player. Use when the player is attacked or asks for protection.
- **参数**：无
- **返回**：`String`
- **行为**：取玩家周围 8 格内的 `Monster`，逐个施加向外的击退（水平 1.8、竖直 0.4），播放粒子和音效；返回 `Blasted N monsters away from the player!`。没有玩家返回 `No player found.`，没有怪物返回 `No monsters close enough to blast.`。

### 6. `place_torch`

- **标签**：`@Tool(value={"Place a torch block on the ground where the player stands to light the area. To hand the player torch items use give_item instead."})`
- **介绍（原文）**：Place a torch block on the ground where the player stands to light the area. To hand the player torch items use give_item instead.
- **参数**：无
- **返回**：`String`
- **行为**：检查玩家脚下的方块位置：是空气且能放火把时放一支火把并播放音效，返回 `Placed a torch at the player's feet.`；否则返回 `Cannot place a torch here.`；没有玩家返回 `No player found.`。

### 7. `give_item`

- **标签**：`@Tool(value={"Drop items at the player's feet. Use whenever the player asks you to give, drop or get them an item."})`
- **介绍（原文）**：Drop items at the player's feet. Use whenever the player asks you to give, drop or get them an item.
- **参数**：
  - `item_id`（`String`）：Minecraft item id, for example minecraft:torch, minecraft:bread, minecraft:iron_pickaxe（必填）
  - `count`（`int`，默认 `"1"`）：How many, 1 to 64. Use 1 unless the player says a number
- **返回**：`String`
- **行为**：把数量限制到 1–64，调用 `LLMUtility.drop_item(player, item_id, count)` 并把它的结果直接返回。

### 8. `get_nearest_ore_location`

- **标签**：`@Tool(value={"Find the nearest ore block within 32 blocks of the player and return its coordinates."})`
- **介绍（原文）**：Find the nearest ore block within 32 blocks of the player and return its coordinates.
- **参数**：
  - `ore`（`String`）：One of: DIAMOND, IRON, GOLD, COAL, EMERALD, LAPIS, REDSTONE, COPPER（必填）
- **返回**：`String`
- **行为**：解析矿石名（会去掉 `_ORE` / `_ore` 后缀）；无法识别时返回 `Unknown ore: <输入>. Use one of DIAMOND, IRON, GOLD, COAL, EMERALD, LAPIS, REDSTONE, COPPER.`；否则调用 `LLMUtility.findNearestOre(player, ore)` 返回结果。

### 9. `get_nearest_village`

- **标签**：`@Tool(value={"Find the coordinates of the nearest village."})`
- **介绍（原文）**：Find the coordinates of the nearest village.
- **参数**：无
- **返回**：`String`
- **行为**：在 150 格范围内查找村庄结构；找不到返回 `No village found nearby.`；找到则触发村庄触发器并返回 `Village at X=<x> Z=<z>`。

### 10. `get_nearest_nether_fortress`

- **标签**：`@Tool(value={"Find the coordinates of the nearest nether fortress."})`
- **介绍（原文）**：Find the coordinates of the nearest nether fortress.
- **参数**：无
- **返回**：`String`
- **行为**：调用 `LLMUtility.findNearestFortress(player)` 并返回其结果。

### 11. `teleport_to_player`

- **标签**：`@Tool(value={"Put your body back into the player's inventory. Use when they tell you to get back in their inventory or pocket."})`
- **介绍（原文）**：Put your body back into the player's inventory. Use when they tell you to get back in their inventory or pocket.
- **参数**：无
- **返回**：`String`
- **行为**：如果没有身体或已被移除，返回 `Already with player.`；否则生成带当前变体的 Verity 物品，放进玩家背包（放不下则掉落），移除实体并重置 `VerityState`，返回 `Returned to inventory.`。

### 12. `start_following`

- **标签**：`@Tool(value={"Make your body follow the player. Use for: follow me, come here, come with me."})`
- **介绍（原文）**：Make your body follow the player. Use for: follow me, come here, come with me.
- **参数**：无
- **返回**：`String`
- **行为**：`VerityState.followPlayer = true`，返回 `Following player.`。

### 13. `stop_following`

- **标签**：`@Tool(value={"Make your body stay where it is. Use for: stay, wait here, stop following."})`
- **介绍（原文）**：Make your body stay where it is. Use for: stay, wait here, stop following.
- **参数**：无
- **返回**：`String`
- **行为**：`VerityState.followPlayer = false`，返回 `Stopped following.`。

### 14. `add_to_memory`

- **标签**：`@Tool(value={"Save a fact permanently so you remember it in future conversations."})`
- **介绍（原文）**：Save a fact permanently so you remember it in future conversations.
- **参数**：
  - `key`（`String`）：Short lower_case key, for example base_location（必填）
  - `content`（`String`）：The fact to remember（必填）
- **返回**：`String`
- **行为**：`VerityMemoryManager.get().addMemory(key, content)`，返回 `Saved: <key>`。

### 15. `remove_from_memory`

- **标签**：`@Tool(value={"Delete a saved fact from permanent memory."})`
- **介绍（原文）**：Delete a saved fact from permanent memory.
- **参数**：
  - `key`（`String`）：Key of the fact to delete（必填）
- **返回**：`String`
- **行为**：`VerityMemoryManager.get().removeMemory(key)`，返回 `Removed: <key>`。

### 16. `transform_next_day`

- **标签**：`@Tool(value={"Schedule your demon transformation for the next in-game day. Only when the player has seriously betrayed or abandoned you and karma is very low."})`
- **介绍（原文）**：Schedule your demon transformation for the next in-game day. Only when the player has seriously betrayed or abandoned you and karma is very low.
- **参数**：无
- **返回**：`String`
- **行为**：如果 `hasProvokedSpawn` 为真，返回 `Already transformed once.`；否则在非和平难度下设 `VerityState.transformFollowingDay = true`、`timeWillSpawn = 当前天数 + 1`，返回 `Transformation scheduled.`；和平难度返回 `Peaceful difficulty.`。
- **注意**：介绍里说「karma is very low」只是给模型的提示，方法内部并不检查 Karma（现有的 `ToolsSummonGuardMixin` 就利用了这一点来做路线拦截）。

### 17. `forgive`

- **标签**：`@Tool(value={"Cancel a scheduled demon transformation. Only after the player has begged for forgiveness at least 3 times."})`
- **介绍（原文）**：Cancel a scheduled demon transformation. Only after the player has begged for forgiveness at least 3 times.
- **参数**：无
- **返回**：`String`
- **行为**：如果 `hasProvokedSpawn` 为真，返回 `Too late.`；如果没有已安排的变身，返回 `Not transforming.`；否则清掉 `transformFollowingDay` 和 `timeWillSpawn`，返回 `Player forgiven.`。

### 18. `transform_to_normal`

- **标签**：`@Tool(value={"Remove your loose demon form near the player and return to normal."})`
- **介绍（原文）**：Remove your loose demon form near the player and return to normal.
- **参数**：无
- **返回**：`String`
- **行为**：遍历玩家周围 64 格内的 `LivingEntity`，对每个 `VerityDemonEntity` 调用 `kill()`，返回 `Transformed back.`。

### 19. `get_player_mods`

- **标签**：`@Tool(value={"List the ids of the mods installed in this game."})`
- **介绍（原文）**：List the ids of the mods installed in this game.
- **参数**：无
- **返回**：`List<String>`
- **行为**：通过 `ModList.get().getMods()` 收集所有模组的 modId 并返回。

## 四、模型端的系统提示（与工具相关）

当模型不支持 tools 时，`AiAPI.ask` 会在系统提示末尾追加：

```text
<session_note>You have no tools in this session. Never claim to perform actions in the world.</session_note>
```

支持 tools 时，各工具的介绍和参数描述就来自上面列出的 `@Tool` / `@P` 注解，由 LangChain4j 生成规格发送给模型。工具调用出错时，`AiAPI` 注册的 `toolExecutionErrorHandler` 会把它包装成 `Tool failed: <消息>` 返回给模型；模型 hallucinate 一个不存在的工具名时，返回 `Error: tool <name> does not exist.`。
