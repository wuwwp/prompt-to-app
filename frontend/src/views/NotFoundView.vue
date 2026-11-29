<template>
  <div class="notfound">
    <div class="code">404</div>
    <p class="muted">页面不存在</p>
    <router-link to="/"><a-button type="primary">回到首页</a-button></router-link>
  </div>
</template>

<style scoped>
.notfound {
  min-height: 100vh;
  display: grid;
  place-content: center;
  justify-items: center;
  gap: 12px;
  background: var(--paper);
}

.code {
  font-size: 56px;
  font-weight: 700;
  letter-spacing: -0.04em;
  color: var(--accent);
}
</style>
