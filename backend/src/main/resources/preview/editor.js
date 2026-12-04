/*
 * 预览副本里的点选脚本。只在编辑模式注入，平台的下载与部署产物不含此文件。
 * 与平台页面通过 postMessage 通信：平台发 {type:'onetoall-edit-mode', enabled}，
 * 脚本回报 {type:'element-selected', selector, tag, text, pagePath}。
 */
(function () {
  if (window.parent === window) return;

  var OUTLINE = '2px solid #c2410c';
  var PICKABLE = 'h1,h2,h3,h4,h5,h6,p,button,a,li,div,section,main,header,footer,'
    + 'article,aside,nav,form,input,textarea,select,label,td,th,img';
  var enabled = false;
  var highlighted = null;

  function pickTarget(el) {
    if (!el || el.nodeType !== 1) return null;
    return el.closest(PICKABLE) || el;
  }

  function escapeIdent(value) {
    if (window.CSS && window.CSS.escape) return window.CSS.escape(String(value));
    return String(value).replace(/[^a-zA-Z0-9_-]/g, function (ch) {
      return '\\' + ch;
    });
  }

  function selectorFor(el) {
    if (!el || el.nodeType !== 1) return '';
    if (el.id) return el.tagName.toLowerCase() + '#' + escapeIdent(el.id);
    var parts = [];
    var node = el;
    while (node && node.nodeType === 1 && node !== document.documentElement) {
      var tag = node.tagName.toLowerCase();
      if (node.id) {
        parts.unshift(tag + '#' + escapeIdent(node.id));
        break;
      }
      var parent = node.parentElement;
      if (!parent) {
        parts.unshift(tag);
        break;
      }
      var siblings = Array.prototype.filter.call(parent.children, function (child) {
        return child.tagName === node.tagName;
      });
      var index = siblings.indexOf(node) + 1;
      var classes = node.classList
        ? Array.prototype.map.call(node.classList, function (name) {
            return '.' + escapeIdent(name);
          }).join('')
        : '';
      parts.unshift(tag + classes + ':nth-of-type(' + index + ')');
      node = parent;
    }
    return parts.join(' > ');
  }

  function pagePath() {
    var file = (window.location.pathname.split('/').pop() || '').trim();
    return file.indexOf('.') >= 0 ? file : 'index.html';
  }

  function visibleText(el) {
    var value = el && 'value' in el ? el.value : '';
    var content = value || (el ? el.textContent : '') || '';
    return content.trim().slice(0, 200);
  }

  function clearHighlight() {
    if (!highlighted) return;
    highlighted.style.outline = highlighted.dataset.onetoallOutline || '';
    delete highlighted.dataset.onetoallOutline;
    highlighted = null;
  }

  document.addEventListener('mousemove', function (event) {
    if (!enabled) return;
    var el = pickTarget(event.target);
    if (!el || el === highlighted) return;
    clearHighlight();
    highlighted = el;
    el.dataset.onetoallOutline = el.style.outline;
    el.style.outline = OUTLINE;
  }, true);

  document.addEventListener('click', function (event) {
    if (!enabled) return;
    var el = pickTarget(event.target);
    if (!el) {
      window.parent.postMessage({
        source: 'onetoall-preview',
        type: 'element-missed',
        tag: ''
      }, '*');
      return;
    }
    event.preventDefault();
    event.stopPropagation();
    window.parent.postMessage({
      source: 'onetoall-preview',
      type: 'element-selected',
      selector: selectorFor(el),
      tag: el.tagName.toLowerCase(),
      text: visibleText(el),
      pagePath: pagePath()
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
