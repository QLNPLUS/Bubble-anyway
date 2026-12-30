
## Bubble Anyway

Forge 1.20.1 的通用高优先级信息气泡提示模组。

### 特性

- `/bubble show <targets> <json>` 触发提示
- `/bubble clear [targets]` 清除提示
- 注册在 Forge GUI overlay 的最上层，可覆盖常规 HUD 与其他界面上的 GUI 内容
- 九宫格锚点：`TOP_LEFT`、`CENTER_TOP`、`TOP_RIGHT`、`CENTER_LEFT`、`CENTER`、`CENTER_RIGHT`、`BOTTOM_LEFT`、`CENTER_BOTTOM`、`BOTTOM_RIGHT`
- 动画：`FADE`、`SLIDE_FROM_LEFT`、`SLIDE_FROM_RIGHT`、`SLIDE_FROM_TOP`、`SLIDE_FROM_BOTTOM`
- `x`/`y` 是相对锚点的像素偏移；`fontSize` 是缩放倍数
- 支持换行、自动换行、颜色、加粗、斜体、下划线、删除线、乱码、阴影
- 支持文本左对齐、居中、右对齐
- 支持通过物品 ID 显示 Minecraft 物品图标，图标位于文字左侧，并可分别微调图标和文字的 X/Y 偏移
- 支持气泡出现音效，默认使用 Minecraft 按钮音效
- 省略 `width`、`height` 时自动根据文字、换行和图标计算气泡尺寸
- 支持 `background` 纹理资源路径，例如 `bubble_anyway:textures/gui/example.png`
- `backgroundBorder` 大于 0 时启用九宫格背景；四角和四条边保持边框像素，中间区域自动拉伸。`backgroundGuide` 可跳过边框与中心之间的参考线像素，例如 66×66 图片使用 `backgroundBorder:8, backgroundGuide:1`。省略或设为 0 时整张 PNG 按气泡区域绘制
- 支持 `priority`、`id`、`replace`；气泡会根据屏幕空间自动排队，不使用固定数量上限
- 支持 `duration: -1` 创建永久气泡，并用同 ID 的 `remove: true` 请求播放原气泡的退出动画
- 文字颜色使用 `textColor`，也兼容 `color`；支持 `#RRGGBB`、`#AARRGGBB` 或整数
- 支持可复用主题：主题定义来自数据包或 `config/bubble_anyway/themes.json`
- 主题气泡优先读取客户端本地主题；本地不存在时才按需向服务器请求对应主题
- 支持多段文本：标题和副标题可以分别设置颜色、字号、粗体、斜体和阴影
- 支持 PNG 纹理图标，并让图标跟随气泡的透明度和滑入滑出动画
- 支持在文本下方添加多个可点击控件，支持横向/纵向布局、对齐、控件数据和按下后关闭
- 控件支持主题样式以及 normal、hover、pressed、disabled 状态；按钮 PNG 使用与背景相同的九宫格逻辑
- Java API 和 KubeJS 均可监听控件点击事件，并获取玩家、气泡 ID、控件 ID 和自定义数据
- 提供 `BubbleSpec.builder()`、`BubbleControl.builder()` 和 `BubbleControls.builder()` Builder API
- 可选接管原版成就、配方解锁以及 FTB Quests Toast，开关和主题 ID 位于客户端 TOML 配置

### 指令示例

```text
/bubble show @a {"id":"welcome","text":"欢迎进入服务器\n祝你游戏愉快","color":"#FFFFFF","backgroundColor":"#E6111720","anchor":"CENTER_TOP","x":0,"y":18,"animation":"SLIDE_FROM_TOP","duration":100,"fadeIn":8,"fadeOut":12,"priority":100,"fontSize":1.0,"bold":true}
```

带九宫格 PNG 的示例：

```text
/bubble show @a {"id":"notice","text":"这段文字可以变长","icon":"minecraft:diamond","iconSize":16,"iconGap":6,"iconOffsetX":2,"iconOffsetY":-1,"textOffsetX":4,"textOffsetY":1,"background":"bubble_anyway:textures/gui/background.png","backgroundBorder":8,"backgroundGuide":1,"width":240,"padding":12,"textAlign":"CENTER","anchor":"CENTER_TOP","y":18,"animation":"SLIDE_FROM_TOP","fadeIn":10,"fadeOut":14,"duration":100,"priority":100,"replace":true}
```

清除所有玩家的气泡：

```text
/bubble clear
```

### 主题

数据包主题放在 `data/<命名空间>/bubble_anyway/themes/<主题路径>.json`，例如：

```text
data/my_mod/bubble_anyway/themes/quest_notice.json
```

文件内容只需要填写希望预设的字段，`text` 可以省略：

```json
{
  "textColor": "#FFFFFFFF",
  "background": "bubble_anyway:textures/gui/background.png",
  "backgroundBorder": 8,
  "backgroundGuide": 1,
  "padding": 12,
  "textAlign": "CENTER",
  "anchor": "CENTER_TOP",
  "y": 18,
  "animation": "SLIDE_FROM_TOP",
  "fadeIn": 8,
  "fadeOut": 12,
  "duration": 100,
  "priority": 100,
  "replace": true
}
```

上面的主题 ID 是 `my_mod:quest_notice`。管理员也可以创建 `config/bubble_anyway/themes.json`，配置文件中的同名主题会覆盖数据包主题：

```json
{
  "themes": {
    "bubble_anyway:warning": {
      "textColor": "#FFFFFFFF",
      "backgroundColor": "#D9A83232",
      "padding": 10,
      "anchor": "CENTER_TOP",
      "y": 18,
      "animation": "SLIDE_FROM_TOP",
      "duration": 100,
      "priority": 200
    }
  }
}
```

执行 `/reload` 会重新加载服务器数据包和服务器配置主题，并向当前在线客户端同步完整主题目录，使客户端刷新本地主题缓存。主题中的 `background` 和 `sound` 仍然引用客户端已有的资源；数据包本身不会把 PNG 上传给客户端，因此 PNG 应由本模组、第三方 mod 或客户端资源包提供。

客户端本地主题可以放在客户端资源包或第三方 mod 的资源中：

```text
assets/<命名空间>/bubble_anyway/themes/<主题路径>.json
```

也可以放在客户端的 `config/bubble_anyway/themes.json`。客户端查找顺序是：客户端配置、客户端资源主题、按需缓存的服务器主题；如果同名，客户端配置优先于资源主题，客户端本地主题优先于服务器回退主题。

服务器不会在玩家登录时主动发送整套主题目录。第一次遇到客户端没有的主题时，客户端才请求这一条主题定义；收到后缓存到当前连接，后续气泡只发送主题 ID、气泡 ID、文字和覆盖字段。主题完整配置时，实际气泡包就只需要主题 ID 和文字，气泡 ID 只有在填写了 `id` 时才会额外发送。

使用主题的短指令：

```text
/bubble show theme @a bubble_anyway:warning 服务器将在五分钟后重启
```

最后的文字会覆盖主题中的 `text`。旧的 `/bubble show <targets> <json>` 仍然可用。

推荐的统一 JSON 格式如下；有 `theme` 时，其余未填写字段都从本地主题读取：

```javascript
BubbleAnyway.showJson(JSON.stringify({
  id: 'showcase_top_left',
  theme: 'testtheme',
  text: 'text'
}));
```

如果服务器发送这类 JSON，服务端只会把 `theme`、`id`、`text` 以及明确覆盖的字段转成主题气泡包，不会把主题的完整参数重复发送。

### KubeJS 服务端

把 `examples/kubejs/server_scripts/bubble_anyway_example.js` 复制到 KubeJS 的 `server_scripts` 目录即可。服务端脚本直接调用模组 API，通过服务器网络包发送到目标客户端，不执行 `/bubble` 指令。

```javascript
const BubbleServer = Java.loadClass('com.bubbleanyway.kubejs.BubbleKubeJSServerApi');

PlayerEvents.loggedIn(event => {
  BubbleServer.showJson(event.player, JSON.stringify({
    text: '欢迎进入服务器',
    icon: 'minecraft:diamond',
    animation: 'SLIDE_FROM_TOP',
    duration: 100
  }));
});
```

服务器事件中可用的方法：`showJson(player, json)`、`showAllJson(server, json)`、`show(player, text)`、`showAll(server, text)`、`showTheme(player, themeId, text)`、`showThemeJson(player, themeId, overridesJson)`、`showAllTheme(server, themeId, text)`、`showAllThemeJson(server, themeId, overridesJson)`、`clear(player)`、`clearAll(server)`。

气泡控件支持多个按钮。常用场景可以直接使用控件 ID 作为键，不需要额外的 `items` 数组：

```javascript
BubbleServer.showJson(event.player, JSON.stringify({
  id: 'confirm_dialog',
  text: '是否领取新手奖励？',
  controls: {
    layout: 'HORIZONTAL',
    align: 'CENTER',
    gap: 6,
    confirm: {
      text: '确定',
      data: { reward: 'minecraft:diamond', count: 1 }
    },
    cancel: { text: '取消' }
  }
}));
```

也可以直接写成 `controls: [{id: 'confirm', text: '确定'}]`。完整的 `controls.items` 写法仍然支持，适合需要明确控制顺序或配置多个共享样式的场景。

主题调用示例：

```javascript
const BubbleServer = Java.loadClass('com.bubbleanyway.kubejs.BubbleKubeJSServerApi');

PlayerEvents.loggedIn(event => {
  BubbleServer.showJson(event.player, JSON.stringify({
    id: 'login_theme_hint',
    theme: 'bubble_anyway:warning',
    text: '欢迎回来'
  }));
});

// 只覆盖主题中的文字和优先级，其他样式继续使用主题预设。
BubbleServer.showThemeJson(event.player, 'my_mod:quest_notice', JSON.stringify({
  text: '任务已完成',
  priority: 250
}));

// 主题也支持按控件 ID 批量覆盖，并且可以加入新控件。
BubbleServer.showJson(event.player, JSON.stringify({
  theme: 'my_mod:confirm_dialog',
  text: '是否领取奖励？',
  controls: {
    confirm: { text: '领取', data: { quest: 'my_mod:first_quest' } },
    cancel: { text: '以后再说' },
    details: { text: '查看详情', closeOnPress: false }
  }
}));
```

### KubeJS 客户端

把 `examples/kubejs/client_scripts/bubble_anyway_client_example.js` 复制到 KubeJS 的 `client_scripts` 目录。客户端脚本先用 `Java.loadClass` 加载本模组的本地桥接类，再直接调用，不经过服务器：

```javascript
const BubbleAnyway = Java.loadClass('com.bubbleanyway.kubejs.BubbleKubeJSBindings');
BubbleAnyway.show('本地提示');
BubbleAnyway.showJson(JSON.stringify({
  id: 'local_hint',
  text: '客户端脚本触发',
  anchor: 'CENTER_BOTTOM',
  y: 40,
  animation: 'FADE',
  sound: 'minecraft:ui.button.click',
  soundVolume: 1.0,
  soundPitch: 1.0,
  priority: 50
}));
BubbleAnyway.clear();
```

客户端 KubeJS 也可以调用本地配置主题：

```javascript
BubbleAnyway.showJson(JSON.stringify({
  id: 'showcase_top_left',
  theme: 'bubble_anyway:warning',
  text: '这是客户端本地提示'
}));

BubbleAnyway.showJson(JSON.stringify({
  theme: 'bubble_anyway:warning',
  text: '只覆盖文字',
  textAlign: 'RIGHT'
}));
```

最简客户端示例：只填写文字，其余布局参数使用默认值。

```javascript
BubbleAnyway.showJson(JSON.stringify({
  text: '自动适配宽高的提示\n带一个钻石图标',
  icon: 'minecraft:diamond',
  anchor: 'CENTER_TOP',
  y: 18,
  animation: 'SLIDE_FROM_TOP',
  duration: 100
}));
```

多行文本直接在 `text` 中换行。需要让标题和副标题使用不同样式时，可以使用 `textParts`：

```javascript
BubbleAnyway.showJson(JSON.stringify({
  id: 'task_complete',
  textParts: [
    { role: 'title', text: '任务完成' },
    { role: 'subtitle', text: '\n奖励已经发放' }
  ],
  textStyles: {
    title: { color: '#FFFF55', bold: true, scale: 1.1 },
    subtitle: { color: '#FFFFFF', italic: true, scale: 0.9, shadow: false }
  },
  icon: 'minecraft:diamond',
  iconSize: 48,
  background: 'bubble_anyway:textures/gui/background_modern.png',
  backgroundBorder: 8,
  backgroundGuide: 1,
  textAlign: 'LEFT',
  anchor: 'TOP_RIGHT',
  x: -12,
  y: 12,
  width: 280,
  padding: 10,
  animation: 'FADE',
  fadeIn: 0,
  fadeOut: 10,
  duration: 100,
  sound: '',
  replace: true,
  priority: 250,
  layer: 'BELOW_PAUSE'
}));
```

在 KubeJS 的 JavaScript 对象中，换行使用反斜杠加字母 n；不要额外再写一个反斜杠。图标 ID 可以替换为其他模组的物品 ID。

永久显示的气泡可以使用 `duration: -1`。它会保留淡入和滑入动画，但不会自动淡出；移除时发送同一个 `id` 和 `remove: true`，会沿用原气泡的 `fadeOut`、`slideOut` 和 `animation` 播放退出动画。移除请求不需要填写 `text`：

```javascript
BubbleAnyway.showJson(JSON.stringify({
  id: 'long_notice',
  text: '长期显示的提示',
  animation: 'SLIDE_FROM_TOP',
  fadeIn: 8,
  fadeOut: 12,
  slideIn: 8,
  slideOut: 12,
  duration: -1,
  lineSpacing: 4,
  replace: true
}));

BubbleAnyway.showJson(JSON.stringify({
  id: 'long_notice',
  remove: true
}));
```

`lineSpacing` 是文本行之间额外增加的 GUI 像素间距，默认是 `0`；它会参与自动高度计算，也会作用于显式换行和自动换行。

能力演示脚本：`examples/kubejs/client_scripts/bubble_anyway_showcase.js` 使用 `ClientEvents.tick` 延迟轮换九个屏幕区域，展示不同动画、对齐方式、图标、九宫格背景、文本格式和自适应尺寸。

新增功能测试脚本：`examples/kubejs/client_scripts/bubble_anyway_new_features.js` 覆盖多段文本、文本角色样式、PNG 图标、无淡入淡出的滑入、FADE 忽略滑动时间、自动换行、主题覆盖、永久气泡、退出动画和行间距。服务端网络测试脚本位于 `examples/kubejs/server_scripts/bubble_anyway_new_features_server.js`。

原版和 FTB Quests Toast 接管使用 `config/bubble_anyway/client.toml`，主题定义仍放在 `config/bubble_anyway/themes.json`。完整配置示例见 `examples/config/bubble_anyway/client.toml`。

### JSON 字段

`duration`、`fadeIn`、`fadeOut`、`slideIn`、`slideOut` 使用 tick，20 tick 约等于 1 秒。`fadeIn` 和 `fadeOut` 只控制透明度；`slideIn` 和 `slideOut` 只控制 `SLIDE_FROM_*` 的位移动画，`FADE` 模式会忽略它们。设置 `fadeIn: 0, fadeOut: 0, slideIn: 8, slideOut: 0` 可实现完全不透明地从屏幕外弹入。

`text` 必填，`remove: true` 的同 ID 移除请求除外。颜色字段推荐使用 `textColor`，同时兼容 `color`；支持 `#RRGGBB` 或 `#AARRGGBB`。`duration`、`fadeIn`、`fadeOut` 使用 tick，20 tick 约等于 1 秒；`duration: -1` 表示永久显示。`remove: true` 会移除同 ID 的活动或等待中气泡；活动气泡会使用原气泡的退出动画。`width` 和 `height` 省略或设为 `0` 时自动适配；填写后分别固定气泡的最小宽度和最小高度，文字过多时仍会自动增高避免裁切。`maxWidth` 默认 `320`，用于自动宽度过长时换行。`lineSpacing` 默认 `0`，范围 `0` 到 `128`，用于增加文本行之间的 GUI 像素间距，并参与自动高度计算。`textAlign` 支持 `LEFT`、`CENTER`、`RIGHT`，默认是 `LEFT`。`icon` 填物品 ID，例如 `minecraft:diamond`；`iconSize` 默认 `16`，`iconGap` 默认 `6`；`iconOffsetX`、`iconOffsetY` 默认 `0`，用于按 GUI 像素微调图标位置。`textOffsetX`、`textOffsetY` 默认 `0`，用于按 GUI 像素微调文字位置，支持负数。偏移只改变绘制位置，不参与自动宽高计算。`layer` 默认是 `BELOW_PAUSE`，可设为 `ABOVE_PAUSE`；普通气泡默认位于暂停页面下方，成就、配方和 FTB Toast 接管气泡会自动使用 `ABOVE_PAUSE`。`sound` 默认是 `minecraft:ui.button.click`，填写音效资源 ID即可更换；`soundVolume` 默认 `1.0`，范围 `0.0` 到 `2.0`；`soundPitch` 默认 `1.0`，范围 `0.5` 到 `2.0`。将 `sound` 设为空字符串或将 `soundVolume` 设为 `0` 可以关闭音效。普通 64×64 九宫格使用 `backgroundBorder:8`；如果 PNG 是 66×66，并在边框与中心之间保留 1px 黑色参考线，则使用 `backgroundBorder:8, backgroundGuide:1`，参考线不会参与拼接或显示。PNG 放在 `src/main/resources/assets/bubble_anyway/textures/gui/` 下，资源路径不写 `assets/`。

## Optional Sightplane appearance

Install a compatible Sightplane UI Library on this client (the Sightplane host is not required). Standard notification bubbles adopt its font, shared hairline panel edge and button face. Custom texture backgrounds or explicit non-default fills retain their original presentation. Open Sightplane Config Mod (F7) and choose **Bubble Anyway** to change the skin, Gaussian filter, tint colour, blur strength or tint opacity. Apply commits the local owner-backed settings; Cancel discards drafts. The five notification properties live in config/bubble_anyway/sightplane-appearance.toml; the former Forge appearance.sightplaneUi value seeds the new file only when it is first created. The server needs no UI library. Bubble priority, controls, dismissal, icons and packet format are unchanged.

In game, use `/bubbleui sightplane false` to restore the original appearance immediately, or `/bubbleui sightplane true` to opt back in. This client-only setting persists between sessions. Standard bubble insets and control gaps track the library density; authored custom textures, colors, and non-default padding remain intact.
