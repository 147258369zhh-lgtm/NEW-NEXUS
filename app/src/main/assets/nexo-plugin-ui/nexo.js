(function (global) {
  'use strict';
  if (global.__nexoSdkLoaded) return;
  global.__nexoSdkLoaded = true;

  var pending = Object.create(null);
  var seq = 0;
  var nativeBridge = global.__NexoAndroidBridge;

  // AndroidX WebMessageListener binds this callback to the originating document.
  // Do not resolve native replies through a global function or window messages.
  function receiveNativeReply(event) {
    if (!event || typeof event.data !== 'string') return;
    var reply;
    try {
      reply = JSON.parse(event.data);
    } catch (_) {
      return;
    }
    if (!reply || typeof reply !== 'object' || Array.isArray(reply)) return;
    if (typeof reply.event === 'string') {
      try {
        global.dispatchEvent(new CustomEvent(reply.event, { detail: reply.payload || null }));
      } catch (_) {}
      return;
    }
    if (typeof reply.id !== 'string') return;
    var entry = pending[reply.id];
    if (!entry) return;
    if (typeof reply.streamChunk === 'string') {
      if (typeof entry.onChunk === 'function') {
        try { entry.onChunk(reply.streamChunk); } catch (_) {}
      }
      return;
    }
    if (typeof reply.ok !== 'boolean') return;
    delete pending[reply.id];
    if (reply.ok) {
      try {
        if (reply.payloadJson != null && typeof reply.payloadJson !== 'string') {
          throw new Error('NEXO_BRIDGE_RESPONSE_INVALID');
        }
        entry.resolve(reply.payloadJson == null ? null : JSON.parse(reply.payloadJson));
      } catch (_) {
        entry.reject(new Error('NEXO_BRIDGE_RESPONSE_INVALID'));
      }
    } else {
      var failure = new Error(typeof reply.error === 'string' && reply.error ? reply.error : 'NEXO_BRIDGE_ERROR');
      if (typeof reply.code === 'string') failure.code = reply.code;
      entry.reject(failure);
    }
  }

  if (nativeBridge && typeof nativeBridge.postMessage === 'function') {
    nativeBridge.onmessage = receiveNativeReply;
  }

  function callNative(method, params, onChunk) {
    return new Promise(function (resolve, reject) {
      if (!nativeBridge || typeof nativeBridge.postMessage !== 'function') {
        reject(new Error('NEXO_HOST_BRIDGE_UNAVAILABLE'));
        return;
      }
      if (!params || typeof params !== 'object' || Array.isArray(params)) {
        reject(new Error('NEXO_BRIDGE_PARAMS_INVALID'));
        return;
      }
      var id = 'req_' + (++seq) + '_' + Date.now();
      pending[id] = { resolve: resolve, reject: reject, onChunk: onChunk || null };
      try {
        nativeBridge.postMessage(JSON.stringify({ id: id, method: method, params: params }));
      } catch (e) {
        delete pending[id];
        reject(e);
      }
    });
  }

  var nexo = {
    version: '2.0.0',
    invoke: function (handler, args) {
      return callNative('plugin.invoke', { handler: String(handler || ''), args: args || {} });
    },
    callTool: function (toolId, args) {
      return callNative('plugin.callTool', { toolId: String(toolId || ''), args: args || {} });
    },
    app: {
      info: function () { return callNative('app.info', {}); }
    },
    log: function (level, message) {
      var msg = arguments.length === 1 ? String(level == null ? '' : level) : String(message == null ? '' : message);
      var lvl = arguments.length === 1 ? 'INFO' : String(level || 'INFO').toUpperCase();
      return callNative('log', { level: lvl, message: msg });
    },
    storage: {
      get: function (key) {
        return callNative('storage.get', { key: String(key || '') }).then(function (r) { return r ? r.value : null; });
      },
      set: function (key, value) {
        return callNative('storage.set', { key: String(key || ''), value: value == null ? '' : String(value) });
      },
      remove: function (key) {
        return callNative('storage.remove', { key: String(key || '') }).then(function (r) { return !!(r && r.removed); });
      },
      keys: function (prefix) {
        return callNative('storage.keys', { prefix: String(prefix || '') }).then(function (r) { return (r && r.keys) || []; });
      },
      clear: function () {
        return callNative('storage.clear', {});
      }
    },
    db: {
      query: function (sql, args) {
        return callNative('db.query', { sql: String(sql || ''), args: Array.isArray(args) ? args : [] })
          .then(function (r) { return (r && r.rows) || []; });
      },
      execute: function (sql, args) {
        return callNative('db.execute', { sql: String(sql || ''), args: Array.isArray(args) ? args : [] });
      },
      transaction: function (statements) {
        return callNative('db.transaction', { statements: Array.isArray(statements) ? statements : [] });
      },
      schemaVersion: function () {
        return callNative('db.schemaVersion', {}).then(function (r) { return r ? Number(r.version || 0) : 0; });
      },
      migrate: function (targetVersion, statements) {
        return callNative('db.migrate', {
          targetVersion: Number(targetVersion || 1),
          statements: Array.isArray(statements) ? statements : []
        });
      }
    },
    files: {
      readBase64: function (path) { return callNative('files.readBase64', { path: String(path || '') }); },
      writeBase64: function (path, base64) { return callNative('files.writeBase64', { path: String(path || ''), base64: String(base64 || '') }); },
      exportFile: function (opts) { return callNative('files.export', opts || {}); },
      importFile: function (opts) { return callNative('files.import', opts || {}); }
    },
    models: {
      list: function () { return callNative('models.list', {}); },
      generate: function (opts) {
        return callNative('models.generate', typeof opts === 'string' ? { prompt: opts } : (opts || {}));
      },
      stream: function (opts, onChunk) {
        return callNative('models.stream', typeof opts === 'string' ? { prompt: opts } : (opts || {}), onChunk);
      },
      embed: function (opts) {
        return callNative('models.embed', typeof opts === 'string' ? { text: opts } : (opts || {}));
      }
    },
    speech: {
      asr: function (opts) {
        return callNative('speech.asr', (opts && typeof opts === 'object') ? opts : {});
      },
      tts: function (opts) {
        return callNative('speech.tts', typeof opts === 'string' ? { text: opts } : (opts || {}));
      }
    },
    workspace: {
      list: function (path, opts) {
        var payload = Object.assign({ path: String(path || '') }, (opts && typeof opts === 'object') ? opts : {});
        return callNative('workspace.list', payload);
      },
      readText: function (path, opts) {
        var payload = Object.assign({ path: String(path || '') }, (opts && typeof opts === 'object') ? opts : {});
        return callNative('workspace.readText', payload);
      },
      readBinary: function (path, opts) {
        var payload = Object.assign({ path: String(path || '') }, (opts && typeof opts === 'object') ? opts : {});
        return callNative('workspace.readBinary', payload);
      },
      writeText: function (path, content, opts) {
        var payload = Object.assign(
          { path: String(path || ''), content: String(content == null ? '' : content) },
          (opts && typeof opts === 'object') ? opts : {}
        );
        return callNative('workspace.writeText', payload);
      }
    },
    artifact: {
      list: function (opts) {
        return callNative('artifact.list', (opts && typeof opts === 'object') ? opts : {});
      },
      resolve: function (handleId, opts) {
        var payload = (handleId && typeof handleId === 'object')
          ? Object.assign({}, handleId)
          : Object.assign({ handleId: String(handleId || '') }, (opts && typeof opts === 'object') ? opts : {});
        return callNative('artifact.resolve', payload);
      }
    },
    location: {
      get: function (opts) {
        return callNative('location.get', (opts && typeof opts === 'object') ? opts : {});
      }
    },
    maps: {
      open: function (opts) {
        return callNative('maps.open', (opts && typeof opts === 'object') ? opts : {});
      }
    },
    media: {
      pickImage: function (opts) {
        return callNative('media.pickImage', (opts && typeof opts === 'object') ? opts : {});
      },
      readLatestScreenshot: function (opts) {
        return callNative('media.readLatestScreenshot', (opts && typeof opts === 'object') ? opts : {});
      }
    },
    screen: {
      capture: function (opts) {
        return callNative('screen.capture', (opts && typeof opts === 'object') ? opts : {});
      }
    },
    clipboard: {
      read: function () {
        return callNative('clipboard.read', {});
      },
      write: function (text) {
        var payload = (text && typeof text === 'object') ? text : { text: String(text == null ? '' : text) };
        return callNative('clipboard.write', payload);
      }
    },
    notifications: {
      notify: function (opts) {
        return callNative('notifications.notify', typeof opts === 'string' ? { body: opts } : (opts || {}));
      }
    },
    share: {
      send: function (opts) {
        return callNative('share.send', typeof opts === 'string' ? { text: opts } : (opts || {}));
      }
    },
    tools: {
      list: function () {
        return callNative('tools.list', {}).then(function (r) { return (r && r.tools) || []; });
      },
      invoke: function (name, args, contract) {
        var params = { name: String(name || ''), args: args || {} };
        if (contract) {
          params.providerId = contract.providerId;
          params.providerVersion = contract.providerVersion;
          params.contractVersion = contract.contractVersion;
        }
        return callNative('tools.invoke', params);
      }
    },
    network: {
      fetch: function (url, opts) {
        var payload = Object.assign({ url: String(url || '') }, (opts && typeof opts === 'object') ? opts : {});
        return callNative('network.fetch', payload);
      }
    },
    bus: {
      call: function (target, args, contract) {
        var payload = { target: String(target || ''), args: args || {} };
        if (contract && typeof contract === 'object') {
          if (contract.providerId) payload.providerId = contract.providerId;
          if (contract.providerVersion) payload.providerVersion = contract.providerVersion;
          if (contract.contractVersion) payload.contractVersion = contract.contractVersion;
        }
        return callNative('bus.call', payload);
      }
    },
    permissions: {
      list: function () {
        return callNative('permissions.list', {}).then(function (r) { return (r && r.permissions) || []; });
      },
      check: function (capability, options) {
        var params = { capability: String(capability || '') };
        if (options && typeof options.action === 'string') params.action = options.action;
        if (options && typeof options.target === 'string') params.target = options.target;
        if (options && typeof options.providerId === 'string') params.providerId = options.providerId;
        if (options && typeof options.providerVersion === 'string') params.providerVersion = options.providerVersion;
        if (options && typeof options.contractVersion === 'number') params.contractVersion = options.contractVersion;
        if (options && Object.prototype.hasOwnProperty.call(options, 'args')) params.args = options.args;
        return callNative('permissions.check', params);
      }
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
      showMenu: function () { return callNative('ui.showMenu', {}); },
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
