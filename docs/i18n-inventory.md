# VerityPlus 屏上硬编码字符串清单

生成时间：2026-12-12
扫描范围：`src/main/java` 下全部 `.java`
已排除：代码注释、`Log.*` / `System.out` 日志输出

---

## 总览

**38 个文件，678 处**会显示在屏幕上的中文字面量。

按文件排序：

| 处数 | 文件 | 类型 |
|---:|---|---|
| 110 | `VerityConfigScreenFactory.java` | YACL 界面：标签页、选项名、说明 |
| 84 | `GuideScreen.java` | 引导界面：自绘文字、按钮、提示 |
| 73 | `VerityPlusConfigScreen.java` | YACL 界面：本模组自己的配置页 |
| 54 | `OllamaSetupScreenZh.java` | 自写的中文 Ollama 界面 |
| 45 | `ChatTranslator.java` | **聊天词表本身**（Verity 英文→中文对照） |
| 41 | `OllamaHudTranslator.java` | 自绘的下载进度面板 |
| 40 | `Providers.java` | 提供商列表的名字与说明 |
| 27 | `ModelTablePanel.java` | 模型表格 |
| 19 | `ClientCommands.java` | `/vc` 指令的反馈消息 |
| 19 | `ErrorChatHandler.java` | 报错分析消息 |
| 17 | `ProxyPanel.java` | 代理配置面板 |
| 16 | `ApiKeyValidator.java` | Key 校验结论 |
| 12 | `FeedbackReminder.java` | 报错后的反馈入口提示 |
| 12 | `OllamaSetupRows.java` | Ollama 模型列表行 |
| 12 | `GuideTexts.java` | 引导文案常量（本来就是集中存放的） |
| 11 | `VerityMemoryManager.java` | 记忆修复/删除的结果消息 |
| 10 | `EndpointValidator.java` | Endpoint 校验结论 |
| 9 | `ModelRow.java` | 模型行 |
| 9 | `ResumePrompt.java` | 「是否继续引导」弹窗 |
| 8 | `GameState.java` | 状态文件里的说明注释 |
| 6 | `VerityPlus.java` | 模组初始化日志/常量 |
| 6 | `OllamaUninstallScreenZh.java` | Ollama 卸载界面 |
| 5 | `OllamaHudScreenHook.java` | 进度面板的界面钩子 |
| 5 | `ModelPresets.java` | 模型预设名与说明 |
| 4 | `ProxyConfig.java` | 代理协议名 |
| 4 | `SponsorScreen.java` | 赞助界面 |
| 3 | `TitleButtonTranslator.java` | 标题界面按钮译文 |
| 2 | `KeyBindings.java` | 按键绑定分类名 |
| 2 | `AiModelInfo.java` | 模型能力标签 |
| 2 | `PromptAssembler.java` | 提示词占位符相关 |
| 2 | `PromptTemplate.java` | 提示词模板相关 |
| 2 | `ModsListScreen.java` | 模组列表界面 |
| 2 | `RestartPrompt.java` | 「需要重启」弹窗 |
| 1 | `AudioHudText.java` | 录音提示（用 Mixin 改的那句） |
| 1 | `DisconnectScreenTranslator.java` | 断线界面译文 |
| 1 | `ModpackHelperBridge.java` | ModpackHelper 桥接 |
| 1 | `OriginalConfigBackHook.java` | 原版配置返回钩子 |
| 1 | `OpenUrlScreen.java` | 打开链接的提示 |

---

## 关键判断：不是一个性质的问题

这 678 处里，**真正适合抽成 lang 键的只有一部分**。分三类：

### A. 应当抽（约 300 处）

用户界面上直接显示、且与实现逻辑无关的文案：

- YACL 标签页名、选项名、选项说明 → `VerityConfigScreenFactory` / `VerityPlusConfigScreen`
- 引导界面的正文与按钮 → `GuideScreen` / `GuideTexts`
- 各校验器的结论文字 → `EndpointValidator` / `ApiKeyValidator`
- 弹窗类 → `ResumePrompt` / `RestartPrompt` / `SponsorScreen`

### B. 不该抽（约 340 处）

**这些本身就是译文，抽成键没有意义**：

| 文件 | 处数 | 为什么不该抽 |
|---|---:|---|
| `ChatTranslator.java` | 45 | 它就是「Verity 英文 → 中文」的对照表。键是英文原文，值是中文，已经是翻译数据了 |
| `OllamaSetupScreenZh.java` | 54 | 自写的中文界面，替代 Verity 原版英文界面。它存在的意义就是中文 |
| `OllamaHudTranslator.java` | 41 | 同上，替代 Verity 自绘面板 |
| `OllamaSetupRows.java` | 12 | 同上 |
| `OllamaUninstallScreenZh.java` | 6 | 同上 |
| `TitleButtonTranslator.java` | 3 | 译文数据 |
| `DisconnectScreenTranslator.java` | 1 | 译文数据 |
| `AudioHudText.java` | 1 | 译文数据 |

**这 163 处是把英文换成中文的「翻译器」，不是「待翻译的中文」。**
把它们抽成 lang 键只会绕一圈：`lang` 里存中文 → 读出来还是中文。

### C. 边界（约 130 处）

`ModelPresets`、`Providers`、`ModelTablePanel`、`ModelRow`、`AiModelInfo`
里的厂商名、模型名、能力标签：「DeepSeek」「qwen3」「支持工具」这类。

- 厂商名/模型名：**不翻译**（专有名词）
- 「支持/不支持/未知」这类标签：**应当抽**

---

## 如果要真做，建议分三步

### 第 1 步：只做 A 类（约 300 处，6~8 个文件）

新增 `assets/verityplus/lang/zh_cn.json` + `en_us.json`，
项目约定用 `Component.translatable("verityplus.xxx")`。

只改：

```
VerityConfigScreenFactory.java   110
VerityPlusConfigScreen.java       73
GuideScreen.java                  84
GuideTexts.java                   12
EndpointValidator.java            10
ApiKeyValidator.java              16
ResumePrompt.java                  9
RestartPrompt.java                 2
```

好处：这 8 个文件是「玩家最常看到」的界面，抽完就能支持英文游戏语言。
风险：YACL 的 `.name(Component)` / `.description()` 本来就要 `Component`，
替换成 `translatable` 是机械改动，**不需要实机验证**也能确认不出错。

### 第 2 步：C 类里的标签部分（约 20 处）

`AiModelInfo` 的能力标签、「支持/不支持/未知」。

### 第 3 步：B 类**不动**

那些是翻译器，不是被翻译对象。

---

## 我不建议现在就做全量

理由：

1. **678 处里 340 处抽了是负收益**——把「译文数据」变成「键→译文」要多一层间接，
   而且 `ChatTranslator` 的整句表本来就是给 `match()` 用的，改成键值对要重写匹配逻辑。
2. **改动面覆盖 38 个文件**，`ChatTranslator`、`GuideScreen` 这些还是最近刚改过的，
   全量重写会把已有的实测结论（比如录音提示、测试版提醒页）一起推翻重来。
3. **没有第二个语言**。项目现在只有简体中文玩家会看到中文，
   `zh_cn.json` 抽出来之后 `en_us.json` 里放什么？要么放 Verity 原文（等于多一层），
   要么也放中文（没意义）。

## 什么时候值得做

- 你想让**非简体中文玩家**也能看懂界面（那需要真的写一份英文文案）
- 或者你想让界面文案能**脱离代码修改**（不用重新编译）

如果是这两条之一，按第 1 步做 A 类就够了，300 处、8 个文件、影响面可控。

---

## 附：完整逐条清单

见同目录 `i18n_inventory_full.txt`。
