# Vue 产物模板

生成中等/复杂应用时，平台把模型写出的 `src/` 源码放进这个目录，执行 `vue-tsc --noEmit && vite build`，再把 `dist` 作为预览与发布产物，源码保存在版本文件的 `source/` 下，供后续点选修改。

- 依赖版本固定，模型不能修改 `package.json` 与 `vite.config.ts`。
- 部署前运行一次 `bash setup.sh` 预装依赖；生成时不会联网安装。
- 模板入口：`src/main.ts`（挂载 Arco + 路由）、`src/App.vue`（`<router-view />`）、`src/router/index.ts`。
- 构建输出使用相对路径（`base: './'`），预览和发布都挂在子路径下。
