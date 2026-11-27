(function (global) {
  'use strict';
  global.NexoUI = {
    el: function (tag, attrs, children) {
      var node = document.createElement(tag);
      if (attrs) {
        Object.keys(attrs).forEach(function (k) {
          if (k === 'class') node.className = attrs[k];
          else if (k === 'onClick' && typeof attrs[k] === 'function') node.addEventListener('click', attrs[k]);
          else node.setAttribute(k, attrs[k]);
        });
      }
      (children || []).forEach(function (c) {
        if (c == null) return;
        node.appendChild(typeof c === 'string' ? document.createTextNode(c) : c);
      });
      return node;
    },
    renderStats: function (container, items) {
      container.innerHTML = '';
      var grid = global.NexoUI.el('div', { class: 'nexo-stat-grid' });
      (items || []).forEach(function (it) {
        grid.appendChild(global.NexoUI.el('div', { class: 'nexo-stat' }, [
          global.NexoUI.el('div', { class: 'nexo-stat-label' }, [String(it.label || '')]),
          global.NexoUI.el('div', { class: 'nexo-stat-value' }, [String(it.value == null ? '-' : it.value)])
        ]));
      });
      container.appendChild(grid);
    }
  };
})(window);
