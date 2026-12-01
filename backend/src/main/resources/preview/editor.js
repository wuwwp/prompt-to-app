/*
 * 预览副本里的点选脚本。只在编辑模式注入，平台的下载与部署产物不含此文件。
 * 与平台页面通过 postMessage 通信：平台发 {type:'onetoall-edit-mode', enabled}，
 * 脚本回报 {type:'element-selected', oid, tag, text}。
 */
(function () {
  if (window.parent === window) return;

  var OUTLINE = '2px solid #c2410c';
  var enabled = false;
  var highlighted = null;

  function closestOid(el) {
    return el && el.closest ? el.closest('[data-oid]') : null;
  }

  function clearHighlight() {
    if (!highlighted) return;
    highlighted.style.outline = highlighted.dataset.onetoallOutline || '';
    delete highlighted.dataset.onetoallOutline;
    highlighted = null;
  }

  document.addEventListener('mousemove', function (event) {
    if (!enabled) return;
    var el = closestOid(event.target);
    if (el === highlighted) return;
    clearHighlight();
    if (!el) return;
    highlighted = el;
    el.dataset.onetoallOutline = el.style.outline;
    el.style.outline = OUTLINE;
  }, true);

  document.addEventListener('click', function (event) {
    if (!enabled) return;
    var el = closestOid(event.target);
    if (!el) {
      window.parent.postMessage({
        source: 'onetoall-preview',
        type: 'element-missed',
        tag: event.target && event.target.tagName ? event.target.tagName.toLowerCase() : ''
      }, '*');
      return;
    }
    event.preventDefault();
    event.stopPropagation();
    window.parent.postMessage({
      source: 'onetoall-preview',
      type: 'element-selected',
      oid: el.getAttribute('data-oid'),
      tag: el.tagName.toLowerCase(),
      text: (el.textContent || '').trim().slice(0, 200)
    }, '*');
  }, true);

  window.addEventListener('message', function (event) {
    if (event.source !== window.parent) return;
    var data = event.data || {};
    if (data.type !== 'onetoall-edit-mode') return;
    enabled = !!data.enabled;
    document.documentElement.style.cursor = enabled ? 'crosshair' : '';
    if (!enabled) clearHighlight();
  });
})();
