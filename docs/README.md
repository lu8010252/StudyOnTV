# docs/

存放项目使用指南、设计规范、截图与历史示意图资源。

## 图像与截图资源

| 路径 | 说明 |
|---|---|
| `screenshots/` | `README.md` 与 `install.md` 引用的各端及 12 语种界面截图 |
| `how-it-works.png` | 历史工作原理流程图，2x PNG，约 141 KB；`README.md` 已改为 ASCII 结构图，不再引用此文件 |
| `how-it-works.svg` | `how-it-works.png` 对应的矢量源文件 |
| `wechat-group.jpg` | 家长交流微信群二维码。**微信群二维码 7 天内失效**，过期时用新的替换同名文件即可 |

如需重新生成历史流程图，编辑 `scripts/gen-how-it-works.mjs` 顶部的 `steps` 数组后执行：

```bash
node scripts/gen-how-it-works.mjs
```

脚本使用纯 Node 生成 SVG，经本机无头 Chrome 导出 2x PNG，再由 Python + Pillow 做调色板压缩。

## 换微信群二维码

1. 导出新的群二维码图片，命名为 `wechat-group.jpg` 放到本目录（覆盖旧文件）；
2. README 里的 `<img>` 不用改。

## 文档索引

- [安装指南](./install.md)
- [UI 设计规范](./STYLEGUIDE.md)
- [远程管理电视：Tailscale / Lucky / frp](./remote-access.md)
- [设备兼容性汇总](./device-compat.md)
- [题库与批改局域网接口](./ai-api.md)
- [局域网 OpenAPI / Swagger 文档](./api.html)
- [与 Home Assistant 联动](./home-assistant.md)
- [集成模板：快捷指令 / Telegram / n8n](../integrations/README.md)
- [统计说明](./analytics.md)
- [版本更新机制](./update.md)
- [贡献指南](../CONTRIBUTING.md)
