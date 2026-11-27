(function (global) {
  'use strict';
  if (global.__nexoSdkLoaded) return;
  global.__nexoSdkLoaded = true;

  var pending = Object.create(null);
  var seq = 0;

  global.__nexoBridgeResolve = function (id, ok, payloadJson, errMsg) {
    var entry = pending[id];
    if (!entry) return;
    delete pending[id];
    if (ok) {
      try {
        entry.resolve(payloadJson ? JSON.parse(payloadJson) : null);
      } catch (e) {
        entry.resolve(payloadJson);
      }
    } else {
      entry.reject(new Error(errMsg || 'NEXO_BRIDGE_ERROR'));
    }
  };

  function callNative(method, params) {
    return new Promise(function (resolve, reject) {
      var bridge = global.__NexoAndroidBridge;
      if (!bridge || typeof bridge.call !== 'function') {
        reject(new Error('NEXO_HOST_BRIDGE_UNAVAILABLE'));
        return;
      }
      var id = 'req_' + (++seq) + '_' + Date.now();
      pending[id] = { resolve: resolve, reject: reject };
      try {
        bridge.call(id, method, JSON.stringify(params || {}));
      } catch (e) {
        delete pending[id];
        reject(e);
      }
    });
  }

  var nexo = {
    version: '1.0.0',
    invoke: function (handler, args) {
      return callNative('plugin.invoke', { handler: String(handler || ''), args: args || {} });
    },
    callTool: function (toolId, args) {
      return callNative('plugin.callTool', { toolId: String(toolId || ''), args: args || {} });
    },
    fs: {
      read: function (uri) { return callNative('fs.read', { uri: String(uri || '') }); },
      write: function (uri, content) { return callNative('fs.write', { uri: String(uri || ''), content: String(content == null ? '' : content) }); },
      list: function (uri) { return callNative('fs.list', { uri: String(uri || 'data://') }); },
      exists: function (uri) { return callNative('fs.exists', { uri: String(uri || '') }); },
      remove: function (uri) { return callNative('fs.delete', { uri: String(uri || '') }); },
      delete: function (uri) { return callNative('fs.delete', { uri: String(uri || '') }); }
    },
    secrets: {
      get: function (key) { return callNative('secrets.get', { key: String(key || '') }); },
      set: function (key, value) { return callNative('secrets.set', { key: String(key || ''), value: value == null ? '' : String(value) }); }
    },
    preferences: {
      get: function (key) { return callNative('preferences.get', { key: String(key || '') }); },
      all: function () { return callNative('preferences.all', {}); }
    },
    agent: {
      chat: function (opts) {
        return callNative('agent.chat', typeof opts === 'string' ? { message: opts } : (opts || {}));
      },
      sendPrompt: function (text) {
        return callNative('agent.chat', { message: String(text || '') });
      },
      tools: function () { return callNative('agent.tools', {}); }
    },
    ui: {
      toast: function (message) { return callNative('ui.toast', { message: String(message || '') }); },
      close: function () { return callNative('ui.close', {}); },
      openUrl: function (url) { return callNative('ui.openUrl', { url: String(url || '') }); },
      openLogin: function (opts) { return callNative('ui.openLogin', opts || {}); },
      openPreferences: function () { return callNative('ui.openPreferences', {}); },
      setResult: function (val) { return callNative('ui.setResult', { value: val }); },
      getContext: function () { return callNative('ui.getContext', {}); }
    },
    toast: function (message) {
      return callNative('ui.toast', { message: String(message || '') });
    },
    events: {
      on: function (name, fn) {
        global.addEventListener('nexo:' + name, function (ev) { fn && fn(ev.detail); });
      },
      emit: function (name, detail) {
        global.dispatchEvent(new CustomEvent('nexo:' + name, { detail: detail }));
      }
    }
  };

  global.nexo = nexo;
  // Compatible alias with upstream extension bridges
  global.aicode = nexo;
})(window);
