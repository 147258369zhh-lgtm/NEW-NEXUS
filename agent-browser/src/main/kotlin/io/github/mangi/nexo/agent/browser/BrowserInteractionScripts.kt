package io.github.mangi.nexo.agent.browser

import org.json.JSONObject

/**
 * Advanced browser interaction primitive scripts (`select_option`, `hover`, `press_key`,
 * `drag_and_drop`, `eval_js`) and smart waiting / network-capture configuration scripts.
 */
internal object BrowserInteractionScripts {
    fun selectOption(
        ref: String?,
        selector: String?,
        x: Int?,
        y: Int?,
        value: String?,
        label: String?,
        index: Int?,
        checked: Boolean?,
    ): String {
        val valLit = value?.let(JSONObject::quote) ?: "null"
        val lblLit = label?.let(JSONObject::quote) ?: "null"
        val idxLit = index?.toString() ?: "null"
        val chkLit = checked?.toString() ?: "null"
        return resolveTargetSnippet(ref, selector, x, y) + """
            target.scrollIntoView({ block: 'center', inline: 'center' });
            var tag = String(target.tagName || '').toLowerCase();
            var inputType = tag === 'input' ? String(target.getAttribute('type') || '').toLowerCase() : '';
            var role = String(target.getAttribute('role') || '').toLowerCase();
            if ((tag === 'input' && (inputType === 'checkbox' || inputType === 'radio')) || role === 'checkbox' || role === 'radio' || role === 'switch') {
              var wantChecked = $chkLit;
              if (tag === 'input') {
                var nextChecked = wantChecked === null ? (inputType === 'radio' ? true : !target.checked) : !!wantChecked;
                if (target.checked !== nextChecked) {
                  target.checked = nextChecked;
                  target.dispatchEvent(new Event('input', { bubbles: true }));
                  target.dispatchEvent(new Event('change', { bubbles: true }));
                }
                return { matched_element: describe(target), control_type: inputType, checked: !!target.checked };
              } else {
                var cur = target.getAttribute('aria-checked') === 'true';
                var desired = wantChecked === null ? !cur : !!wantChecked;
                if (cur !== desired) target.click();
                return { matched_element: describe(target), control_type: role, checked: target.getAttribute('aria-checked') === 'true' };
              }
            }
            if (tag !== 'select') throw new Error('TARGET_NOT_SELECTABLE');
            var options = target.options || [];
            var chosen = null;
            var wantVal = $valLit;
            var wantLbl = $lblLit;
            var wantIdx = $idxLit;
            if (wantVal !== null) {
              for (var i = 0; i < options.length; i++) {
                if (options[i].value === wantVal) { chosen = options[i]; break; }
              }
            }
            if (!chosen && wantLbl !== null) {
              var needle = wantLbl.trim().toLowerCase();
              for (var j = 0; j < options.length; j++) {
                var optText = cleanInline(options[j].label || options[j].text, 200).toLowerCase();
                if (optText === needle) { chosen = options[j]; break; }
              }
              if (!chosen) {
                for (var k = 0; k < options.length; k++) {
                  var optPart = cleanInline(options[k].label || options[k].text, 200).toLowerCase();
                  if (optPart.indexOf(needle) >= 0) { chosen = options[k]; break; }
                }
              }
            }
            if (!chosen && wantIdx !== null && wantIdx >= 0 && wantIdx < options.length) {
              chosen = options[wantIdx];
            }
            if (!chosen) throw new Error('OPTION_NOT_FOUND');
            chosen.selected = true;
            target.value = chosen.value;
            target.dispatchEvent(new Event('input', { bubbles: true }));
            target.dispatchEvent(new Event('change', { bubbles: true }));
            return {
              matched_element: describe(target),
              control_type: 'select',
              selected_value: boundedString(chosen.value, 160),
              selected_label: cleanInline(chosen.label || chosen.text, 160),
              selected_index: chosen.index,
              option_count: options.length
            };
        """.trimIndent()
    }

    fun hover(ref: String?, selector: String?, x: Int?, y: Int?): String =
        resolveTargetSnippet(ref, selector, x, y) + """
            target.scrollIntoView({ block: 'center', inline: 'center' });
            var rect = target.getBoundingClientRect();
            var cx = Math.round(rect.left + rect.width / 2);
            var cy = Math.round(rect.top + rect.height / 2);
            if (typeof PointerEvent === 'function') {
              ['pointerover','pointerenter','pointermove'].forEach(function(kind) {
                target.dispatchEvent(new PointerEvent(kind, { bubbles: kind !== 'pointerenter', cancelable: true, clientX: cx, clientY: cy, pointerType: 'mouse' }));
              });
            }
            ['mouseover','mouseenter','mousemove'].forEach(function(kind) {
              target.dispatchEvent(new MouseEvent(kind, { bubbles: kind !== 'mouseenter', cancelable: true, clientX: cx, clientY: cy }));
            });
            return { matched_element: describe(target), hover_x: cx, hover_y: cy };
        """.trimIndent()

    fun pressKey(
        key: String,
        ref: String?,
        selector: String?,
        x: Int?,
        y: Int?,
        ctrl: Boolean,
        meta: Boolean,
        shift: Boolean,
        alt: Boolean,
    ): String {
        val hasTarget = ref != null || selector != null || (x != null && y != null)
        val targetSetup = if (hasTarget) {
            resolveTargetSnippet(ref, selector, x, y) + "target.focus();\n"
        } else {
            "var doc = activeDoc(); var target = doc.activeElement || doc.body || doc.documentElement;\n"
        }
        return targetSetup + """
            var rawKey = ${JSONObject.quote(key)};
            var keyMap = {
              enter: { key: 'Enter', code: 'Enter', keyCode: 13 },
              escape: { key: 'Escape', code: 'Escape', keyCode: 27 },
              esc: { key: 'Escape', code: 'Escape', keyCode: 27 },
              tab: { key: 'Tab', code: 'Tab', keyCode: 9 },
              backspace: { key: 'Backspace', code: 'Backspace', keyCode: 8 },
              delete: { key: 'Delete', code: 'Delete', keyCode: 46 },
              space: { key: ' ', code: 'Space', keyCode: 32 },
              ' ': { key: ' ', code: 'Space', keyCode: 32 },
              arrowup: { key: 'ArrowUp', code: 'ArrowUp', keyCode: 38 },
              arrowdown: { key: 'ArrowDown', code: 'ArrowDown', keyCode: 40 },
              arrowleft: { key: 'ArrowLeft', code: 'ArrowLeft', keyCode: 37 },
              arrowright: { key: 'ArrowRight', code: 'ArrowRight', keyCode: 39 },
              home: { key: 'Home', code: 'Home', keyCode: 36 },
              end: { key: 'End', code: 'End', keyCode: 35 },
              pageup: { key: 'PageUp', code: 'PageUp', keyCode: 33 },
              pagedown: { key: 'PageDown', code: 'PageDown', keyCode: 34 }
            };
            var spec = keyMap[rawKey.toLowerCase()] || {
              key: rawKey,
              code: rawKey.length === 1 && /[a-z]/i.test(rawKey) ? ('Key' + rawKey.toUpperCase()) : rawKey,
              keyCode: rawKey.length === 1 ? rawKey.toUpperCase().charCodeAt(0) : 0
            };
            var init = {
              key: spec.key, code: spec.code, keyCode: spec.keyCode, which: spec.keyCode,
              bubbles: true, cancelable: true, composed: true,
              ctrlKey: $ctrl, metaKey: $meta, shiftKey: $shift, altKey: $alt
            };
            var downNotCanceled = target.dispatchEvent(new KeyboardEvent('keydown', init));
            if (spec.key === 'Enter' || spec.key.length === 1) {
              target.dispatchEvent(new KeyboardEvent('keypress', init));
            }
            if (downNotCanceled && !$ctrl && !$meta && !$alt) {
              var tag = String(target.tagName || '').toLowerCase();
              if (spec.key === 'Enter') {
                if (tag === 'input' || tag === 'select') {
                  var form = target.form || (target.closest && target.closest('form'));
                  if (form) {
                    if (form.requestSubmit) form.requestSubmit(); else form.submit();
                  }
                } else if (tag === 'button' || tag === 'a') {
                  target.click();
                }
              } else if (spec.key === 'Tab') {
                var focusables = pierceQuerySelectorAll(activeDoc(), 'a[href],button:not([disabled]),input:not([disabled]),textarea:not([disabled]),select:not([disabled]),[tabindex]:not([tabindex="-1"])', 300).filter(visible);
                var idx = focusables.indexOf(target);
                if (focusables.length > 0) {
                  var step = $shift ? -1 : 1;
                  var nextIdx = idx < 0 ? 0 : (idx + step + focusables.length) % focusables.length;
                  focusables[nextIdx].focus();
                  target = focusables[nextIdx];
                }
              } else if (spec.key === 'Backspace' && (tag === 'input' || tag === 'textarea') && !target.readOnly && !target.disabled) {
                var val = String(target.value || '');
                var s = typeof target.selectionStart === 'number' ? target.selectionStart : val.length;
                var e = typeof target.selectionEnd === 'number' ? target.selectionEnd : val.length;
                var nextVal = s !== e ? (val.slice(0, s) + val.slice(e)) : (s > 0 ? val.slice(0, s - 1) + val.slice(s) : val);
                target.value = nextVal;
                target.dispatchEvent(new InputEvent('input', { bubbles: true, inputType: 'deleteContentBackward', data: null }));
              }
            }
            target.dispatchEvent(new KeyboardEvent('keyup', init));
            return {
              key: spec.key, code: spec.code, ctrl: $ctrl, meta: $meta, shift: $shift, alt: $alt,
              matched_element: target instanceof Element ? describe(target) : null
            };
        """.trimIndent()
    }

    fun dragAndDrop(
        srcRef: String?,
        srcSelector: String?,
        sx: Int?,
        sy: Int?,
        dstRef: String?,
        dstSelector: String?,
        tx: Int?,
        ty: Int?,
    ): String {
        val sRefLit = srcRef?.let(JSONObject::quote) ?: "null"
        val sSelLit = srcSelector?.let(JSONObject::quote) ?: "null"
        val sxLit = sx?.toString() ?: "null"
        val syLit = sy?.toString() ?: "null"
        val dRefLit = dstRef?.let(JSONObject::quote) ?: "null"
        val dSelLit = dstSelector?.let(JSONObject::quote) ?: "null"
        val txLit = tx?.toString() ?: "null"
        val tyLit = ty?.toString() ?: "null"
        return """
            var source = resolveTarget($sRefLit, $sSelLit, $sxLit, $syLit);
            var dest = resolveTarget($dRefLit, $dSelLit, $txLit, $tyLit);
            source.scrollIntoView({ block: 'center', inline: 'center' });
            var sr = source.getBoundingClientRect();
            var dr = dest.getBoundingClientRect();
            var scx = Math.round(sr.left + sr.width / 2);
            var scy = Math.round(sr.top + sr.height / 2);
            var dcx = Math.round(dr.left + dr.width / 2);
            var dcy = Math.round(dr.top + dr.height / 2);
            var dt = typeof DataTransfer === 'function' ? new DataTransfer() : null;
            function emitMouse(el, type, cx, cy) {
              el.dispatchEvent(new MouseEvent(type, { bubbles: true, cancelable: true, clientX: cx, clientY: cy, buttons: type === 'mouseup' ? 0 : 1 }));
            }
            function emitDrag(el, type, cx, cy) {
              if (typeof DragEvent === 'function') {
                el.dispatchEvent(new DragEvent(type, { bubbles: true, cancelable: true, clientX: cx, clientY: cy, dataTransfer: dt }));
              } else {
                var ev = new Event(type, { bubbles: true, cancelable: true });
                if (dt) ev.dataTransfer = dt;
                el.dispatchEvent(ev);
              }
            }
            if (typeof PointerEvent === 'function') {
              source.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, cancelable: true, clientX: scx, clientY: scy, pointerId: 1 }));
            }
            emitMouse(source, 'mousedown', scx, scy);
            emitDrag(source, 'dragstart', scx, scy);
            if (typeof PointerEvent === 'function') {
              dest.dispatchEvent(new PointerEvent('pointermove', { bubbles: true, cancelable: true, clientX: dcx, clientY: dcy, pointerId: 1 }));
            }
            emitMouse(dest, 'mousemove', dcx, dcy);
            emitDrag(dest, 'dragenter', dcx, dcy);
            emitDrag(dest, 'dragover', dcx, dcy);
            emitDrag(dest, 'drop', dcx, dcy);
            emitDrag(source, 'dragend', dcx, dcy);
            if (typeof PointerEvent === 'function') {
              dest.dispatchEvent(new PointerEvent('pointerup', { bubbles: true, cancelable: true, clientX: dcx, clientY: dcy, pointerId: 1 }));
            }
            emitMouse(dest, 'mouseup', dcx, dcy);
            return {
              source: describe(source),
              target: describe(dest),
              from: { x: scx, y: scy },
              to: { x: dcx, y: dcy }
            };
        """.trimIndent()
    }

    fun evalJs(script: String, maxResultChars: Int = 12_000): String {
        val clamped = maxResultChars.coerceIn(256, 16_000)
        val exprLit = JSONObject.quote(script)
        return """
            var doc = activeDoc();
            var win = activeWin();
            var code = $exprLit;
            var fn;
            try {
              fn = new Function('document', 'window', 'return (' + code + ');');
            } catch (_) {
              fn = new Function('document', 'window', code);
            }
            var raw = fn.call(win, doc, win);
            var type = raw === null ? 'null' : (Array.isArray(raw) ? 'array' : typeof raw);
            var serialized = null;
            var truncated = false;
            if (raw === undefined) {
              serialized = null;
            } else if (raw instanceof Element) {
              serialized = describe(raw);
              type = 'element';
            } else if (typeof raw === 'string' || typeof raw === 'number' || typeof raw === 'boolean' || raw === null) {
              if (typeof raw === 'string' && raw.length > $clamped) {
                serialized = raw.slice(0, $clamped);
                truncated = true;
              } else {
                serialized = raw;
              }
            } else {
              var seen = typeof WeakSet === 'function' ? new WeakSet() : null;
              var jsonStr = JSON.stringify(raw, function(k, v) {
                if (typeof v === 'object' && v !== null) {
                  if (v instanceof Element) return describe(v);
                  if (seen) {
                    if (seen.has(v)) return '[Circular]';
                    seen.add(v);
                  }
                }
                if (typeof v === 'function') return '[Function]';
                return v;
              });
              if (jsonStr && jsonStr.length > $clamped) {
                serialized = jsonStr.slice(0, $clamped);
                truncated = true;
              } else {
                try { serialized = JSON.parse(jsonStr); } catch (_) { serialized = String(raw).slice(0, $clamped); }
              }
            }
            return { result_type: type, result: serialized, truncated: truncated };
        """.trimIndent()
    }

    fun waitTextState(needle: String, caseSensitive: Boolean = false): String = """
        var doc = activeDoc();
        var root = doc.body || doc.documentElement;
        var collected = collectVisibleText(root, 120000, 12000);
        var haystack = ${if (caseSensitive) "collected.text" else "collected.text.toLowerCase()"};
        var needle = ${JSONObject.quote(if (caseSensitive) needle else needle.lowercase())};
        var idx = haystack.indexOf(needle);
        var snippet = idx >= 0 ? collected.text.slice(Math.max(0, idx - 40), Math.min(collected.text.length, idx + needle.length + 80)) : null;
        return { found: idx >= 0, snippet: snippet, text_length: collected.text.length };
    """.trimIndent()

    fun waitNetworkIdleState(idleMs: Long): String = """
        var dt = window.__nexoDevTools;
        var inFlight = dt && typeof dt.inFlight === 'number' ? dt.inFlight : 0;
        var lastTs = dt && typeof dt.lastActivityTs === 'number' ? dt.lastActivityTs : 0;
        var quietMs = lastTs > 0 ? Math.max(0, Date.now() - lastTs) : $idleMs;
        var ready = document.readyState === 'complete';
        return {
          idle: ready && inFlight <= 0 && quietMs >= $idleMs,
          ready_state: document.readyState,
          in_flight: inFlight,
          quiet_ms: quietMs
        };
    """.trimIndent()

    fun configureNetworkCapture(enabled: Boolean, urlPattern: String?, maxBodyChars: Int): String {
        val patLit = urlPattern?.trim()?.takeIf(String::isNotBlank)?.let(JSONObject::quote) ?: "null"
        val cap = maxBodyChars.coerceIn(512, BrowserDevToolsCollector.MAX_BODY_CHARS)
        return """
            if (!window.__nexoDevTools || typeof window.__nexoDevTools.configureCapture !== 'function') {
              return { configured: false, enabled: $enabled, error: 'DEVTOOLS_NOT_READY' };
            }
            return window.__nexoDevTools.configureCapture($enabled, $patLit, $cap);
        """.trimIndent()
    }

    private fun resolveTargetSnippet(ref: String?, selector: String?, x: Int?, y: Int?): String {
        val refLit = ref?.let(JSONObject::quote) ?: "null"
        val selLit = selector?.let(JSONObject::quote) ?: "null"
        val xLit = x?.toString() ?: "null"
        val yLit = y?.toString() ?: "null"
        return "var target = resolveTarget($refLit, $selLit, $xLit, $yLit);\n"
    }
}
