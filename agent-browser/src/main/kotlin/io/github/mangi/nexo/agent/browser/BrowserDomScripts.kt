package io.github.mangi.nexo.agent.browser

import org.json.JSONObject

/**
 * Agent 浏览器注入页面的读取与交互脚本。
 *
 * DOM 遍历保留节点、时间、字段和输出上限，支持开放 Shadow DOM 穿透、
 * 同源 iframe 上下文与 Set-of-Marks (`e1..e80`) 数字短索引。
 */
internal object BrowserDomScripts {
    fun wrap(body: String): String =
        """
        (function() {
          var MAX_FIELD_CHARS = 240;
          var MAX_URL_CHARS = 320;
          var MAX_DOCUMENT_CHARS = 200000;
          var MAX_SELECTOR_CHARS = 240;

          ${BrowserSomScripts.SOM_PREAMBLE}

          function boundedString(value, limit) {
            var max = Math.max(0, Number(limit) || MAX_FIELD_CHARS);
            var text = String(value == null ? '' : value);
            if (text.length > max * 4) text = text.slice(0, max * 4);
            return text.slice(0, max);
          }
          function cleanInline(value, limit) {
            var max = Math.max(0, Number(limit) || MAX_FIELD_CHARS);
            return boundedString(value, max * 4)
              .replace(/[\t\r\n ]+/g, ' ')
              .trim()
              .slice(0, max);
          }
          function cleanBlock(value, limit) {
            var max = Math.max(0, Number(limit) || MAX_DOCUMENT_CHARS);
            return boundedString(value, max * 2)
              .replace(/\r/g, '')
              .replace(/[\t ]+\n/g, '\n')
              .replace(/\n[\t ]+/g, '\n')
              .replace(/[\t ]{2,}/g, ' ')
              .replace(/\n{3,}/g, '\n\n')
              .trim()
              .slice(0, max);
          }
          function visible(element) {
            if (!element || !(element instanceof Element)) return false;
            if (element.id === '__nexo_som_overlay' || element.getAttribute('data-nexo-overlay') === 'true') return false;
            if (element.tagName && element.tagName.toLowerCase() === 'input' &&
                String(element.getAttribute('type') || '').toLowerCase() === 'hidden') return false;
            var ownerWin = (element.ownerDocument && element.ownerDocument.defaultView) || window;
            var ancestor = element;
            var depth = 0;
            while (ancestor && depth < 40) {
              if (ancestor.hidden || ancestor.hasAttribute('inert') ||
                  ancestor.getAttribute('aria-hidden') === 'true') return false;
              var style = ownerWin.getComputedStyle(ancestor);
              if (style.display === 'none' || style.visibility === 'hidden' ||
                  style.visibility === 'collapse' || style.contentVisibility === 'hidden' ||
                  Number(style.opacity || 1) <= 0) return false;
              if ((style.clip && style.clip !== 'auto') ||
                  (style.clipPath && style.clipPath !== 'none')) return false;
              ancestor = shadowHostOf(ancestor);
              depth++;
            }
            if (ancestor) return false;
            var rect = element.getBoundingClientRect();
            var tag = String(element.tagName || '').toLowerCase();
            if (ownerWin.getComputedStyle(element).display === 'contents' || tag === 'html' || tag === 'body') {
              return true;
            }
            if (rect.right + ownerWin.scrollX <= 0 || rect.bottom + ownerWin.scrollY <= 0) return false;
            return rect.width > 0 && rect.height > 0 && element.getClientRects().length > 0;
          }
          function enabled(element) {
            return visible(element) && !element.disabled &&
              element.getAttribute('aria-disabled') !== 'true' &&
              !element.hasAttribute('inert');
          }
          function editable(element) {
            if (!enabled(element) || element.readOnly) return false;
            if (element.isContentEditable) return true;
            var tag = (element.tagName || '').toLowerCase();
            if (tag === 'textarea') return true;
            if (tag !== 'input') return false;
            var type = String(element.getAttribute('type') || 'text').toLowerCase();
            return !['hidden','file','button','submit','reset','image','checkbox','radio'].includes(type);
          }
          function cssEscape(value) {
            if (window.CSS && CSS.escape) return CSS.escape(boundedString(value, 180));
            return boundedString(value, 180).replace(/[^a-zA-Z0-9_-]/g, function(ch) {
              return '\\' + ch.charCodeAt(0).toString(16) + ' ';
            });
          }
          function selectorFor(element) {
            if (!element || !(element instanceof Element)) return null;
            var rootNode = element.getRootNode ? element.getRootNode() : document;
            var queryRoot = (rootNode && rootNode.querySelectorAll) ? rootNode : document;
            if (element.id) {
              var byId = '#' + cssEscape(element.id);
              try { if (queryRoot.querySelectorAll(byId).length === 1) return byId; } catch (_) {}
            }
            var parts = [];
            var node = element;
            var depth = 0;
            var ownerBody = element.ownerDocument ? element.ownerDocument.body : document.body;
            while (node && node.nodeType === Node.ELEMENT_NODE && node !== ownerBody && depth < 20) {
              var part = String(node.tagName || '').toLowerCase();
              var parent = node.parentElement;
              if (!part) break;
              if (parent) {
                var position = 0;
                var count = 0;
                for (var index = 0; index < parent.children.length && index < 2000; index++) {
                  if (parent.children[index].tagName === node.tagName) {
                    count++;
                    if (parent.children[index] === node) position = count;
                  }
                }
                if (count > 1 && position > 0) part += ':nth-of-type(' + position + ')';
              }
              parts.unshift(part);
              var candidate = parts.join(' > ');
              if (candidate.length > MAX_SELECTOR_CHARS) break;
              try { if (queryRoot.querySelectorAll(candidate).length === 1) return candidate; } catch (_) {}
              node = parent;
              depth++;
            }
            return boundedString(parts.join(' > '), MAX_SELECTOR_CHARS) || null;
          }
          function absoluteUrl(value) {
            if (!value) return null;
            try {
              var doc = activeDoc();
              var parsed = new URL(boundedString(value, 2048), (doc && doc.baseURI) || document.baseURI);
              return boundedString(parsed.href, MAX_URL_CHARS);
            } catch (_) { return null; }
          }
          function collectVisibleText(root, maxChars, nodeLimit, sharedDeadline) {
            var limit = Math.max(0, Math.min(Number(maxChars) || 0, MAX_DOCUMENT_CHARS));
            var maxNodes = Math.max(1, Math.min(Number(nodeLimit) || 1, 12000));
            var parts = [];
            var chars = 0;
            var nodes = 0;
            var truncated = false;
            var deadline = Number(sharedDeadline) || (Date.now() + 500);
            if (!root) return { text: '', truncated: false, nodes: 0 };
            function walkText(container, depth) {
              if (!container || truncated || depth > 50) return;
              var children = container.childNodes || [];
              for (var i = 0; i < children.length; i++) {
                nodes++;
                if (nodes > maxNodes || (nodes % 64 === 0 && Date.now() > deadline)) {
                  truncated = true;
                  return;
                }
                var child = children[i];
                if (child.nodeType === Node.TEXT_NODE) {
                  var parent = shadowHostOf(child);
                  if (!parent || !visible(parent)) continue;
                  var ptag = String(parent.tagName || '').toLowerCase();
                  if (['script','style','noscript','template','svg','canvas','iframe'].includes(ptag)) continue;
                  var remaining = limit - chars;
                  if (remaining <= 0) { truncated = true; return; }
                  var txt = cleanInline(child.nodeValue, Math.min(remaining, 2000));
                  if (!txt) continue;
                  parts.push(txt);
                  chars += txt.length + 1;
                } else if (child.nodeType === Node.ELEMENT_NODE) {
                  var ctag = String(child.tagName || '').toLowerCase();
                  if (['script','style','noscript','template','svg','canvas','iframe'].includes(ctag)) continue;
                  if (!visible(child)) continue;
                  if (child.shadowRoot) walkText(child.shadowRoot, depth + 1);
                  walkText(child, depth + 1);
                }
              }
            }
            if (root.shadowRoot) walkText(root.shadowRoot, 0);
            walkText(root, 0);
            return {
              text: cleanBlock(parts.join('\n'), limit),
              truncated: truncated,
              nodes: Math.min(nodes, maxNodes)
            };
          }
          function visibleText(root, maxChars, nodeLimit, sharedDeadline) {
            return collectVisibleText(root, maxChars, nodeLimit, sharedDeadline).text;
          }
          function describe(element, sharedDeadline) {
            var rect = element.getBoundingClientRect();
            var ref = getSomRef(element);
            return {
              ref: ref,
              selector: selectorFor(element),
              tag: boundedString((element.tagName || '').toLowerCase(), 32),
              role: cleanInline(element.getAttribute('role'), 48) || null,
              text: visibleText(element, 160, 400, sharedDeadline),
              aria_label: cleanInline(element.getAttribute('aria-label'), 100),
              placeholder: cleanInline(element.getAttribute('placeholder'), 100),
              href: absoluteUrl(element.getAttribute('href')),
              type: cleanInline(element.getAttribute('type'), 32) || null,
              in_shadow_dom: !!(element.getRootNode && element.getRootNode().host),
              bounds: {
                x: Math.round(rect.left), y: Math.round(rect.top),
                width: Math.round(rect.width), height: Math.round(rect.height)
              }
            };
          }
          function resolveTarget(ref, selector, x, y) {
            var doc = activeDoc();
            var target = null;
            if (ref) {
              target = lookupSomRef(ref);
            }
            if (!target && selector) {
              if (doc === document) {
                target = document.querySelector(selector);
              } else {
                target = doc.querySelector(selector);
              }
              if (!target) target = pierceQuerySelector(doc, selector);
            } else if (!target && Number.isFinite(x) && Number.isFinite(y)) {
              target = elementFromPointDeep(doc, x, y);
            }
            if (!target) throw new Error('TARGET_NOT_FOUND');
            return target;
          }
          function markdownEscape(value) {
            return boundedString(value, 4000).replace(/([\\`*_[\]<>])/g, '\\${'$'}1');
          }
          function markdownState() {
            return {
              parts: [], remainingNodes: 8000, remainingChars: MAX_DOCUMENT_CHARS,
              visited: 0, deadline: Date.now() + 750, truncated: false
            };
          }
          function consumeNode(state) {
            state.visited++;
            state.remainingNodes--;
            if (state.remainingNodes < 0 || (state.visited % 64 === 0 && Date.now() > state.deadline)) {
              state.truncated = true;
              return false;
            }
            return true;
          }
          function emit(state, value) {
            if (state.remainingChars <= 0) {
              state.truncated = true;
              return;
            }
            var text = String(value || '');
            if (text.length > state.remainingChars) {
              text = text.slice(0, state.remainingChars);
              state.truncated = true;
            }
            state.parts.push(text);
            state.remainingChars -= text.length;
          }
          function renderTable(table, state) {
            var output = [];
            var rows = table.rows || [];
            for (var rowIndex = 0; rowIndex < rows.length && rowIndex < 60; rowIndex++) {
              if (!consumeNode(state)) break;
              var row = [];
              var cells = rows[rowIndex].cells || [];
              for (var cellIndex = 0; cellIndex < cells.length && cellIndex < 12; cellIndex++) {
                if (state.truncated || Date.now() > state.deadline) {
                  state.truncated = true;
                  break;
                }
                row.push(visibleText(cells[cellIndex], 300, 200, state.deadline).replace(/\|/g, '\\|'));
              }
              if (row.length) output.push(row);
            }
            if (!output.length) return;
            var width = Math.max.apply(null, output.map(function(row) { return row.length; }));
            output.forEach(function(row) { while (row.length < width) row.push(''); });
            emit(state, '\n\n| ' + output[0].join(' | ') + ' |\n');
            emit(state, '| ' + output[0].map(function() { return '---'; }).join(' | ') + ' |\n');
            for (var index = 1; index < output.length; index++) {
              emit(state, '| ' + output[index].join(' | ') + ' |\n');
            }
            emit(state, '\n');
          }
          function emitChildren(node, depth, state) {
            if (node && node.shadowRoot && !state.truncated) {
              for (var s = 0; s < node.shadowRoot.childNodes.length; s++) {
                if (state.truncated) break;
                emitMarkdown(node.shadowRoot.childNodes[s], depth + 1, state);
              }
            }
            for (var index = 0; index < node.childNodes.length; index++) {
              if (state.truncated) break;
              emitMarkdown(node.childNodes[index], depth + 1, state);
            }
          }
          function emitMarkdown(node, depth, state) {
            if (!node || state.truncated || depth > 60 || !consumeNode(state)) return;
            if (node.nodeType === Node.TEXT_NODE) {
              var text = cleanInline(node.nodeValue, 2000);
              if (text) emit(state, markdownEscape(text) + ' ');
              return;
            }
            if (node.nodeType !== Node.ELEMENT_NODE || !visible(node)) return;
            var tag = String(node.tagName || '').toLowerCase();
            if (['script','style','noscript','template','svg','canvas','iframe','nav','form','button','input','textarea','select'].includes(tag)) return;
            if (/^h[1-6]$/.test(tag)) {
              emit(state, '\n\n' + '#'.repeat(Number(tag.substring(1))) + ' ');
              emit(state, markdownEscape(visibleText(node, 2000, 500, state.deadline)) + '\n\n');
              return;
            }
            if (tag === 'br') { emit(state, '\n'); return; }
            if (tag === 'hr') { emit(state, '\n\n---\n\n'); return; }
            if (tag === 'pre') {
              var pre = visibleText(node, 6000, 1200, state.deadline).replace(/```/g, '``\\`');
              if (pre) emit(state, '\n\n```\n' + pre + '\n```\n\n');
              return;
            }
            if (tag === 'code') {
              emit(state, '`' + visibleText(node, 1000, 300, state.deadline).replace(/`/g, '\\`') + '`');
              return;
            }
            if (tag === 'blockquote') {
              var quote = visibleText(node, 5000, 1200, state.deadline);
              if (quote) emit(state, '\n\n' + quote.split('\n').map(function(line) { return '> ' + line; }).join('\n') + '\n\n');
              return;
            }
            if (tag === 'table') { renderTable(node, state); return; }
            if (tag === 'a') {
              var label = visibleText(node, 600, 300, state.deadline) || cleanInline(node.getAttribute('aria-label'), 160);
              var href = absoluteUrl(node.getAttribute('href'));
              if (label) emit(state, href ? '[' + markdownEscape(label) + '](' + href + ')' : markdownEscape(label));
              return;
            }
            if (tag === 'img') {
              var alt = cleanInline(node.getAttribute('alt'), 200);
              if (alt) emit(state, '[图片：' + markdownEscape(alt) + ']');
              return;
            }
            if (tag === 'ul' || tag === 'ol') {
              emit(state, '\n\n');
              var number = 0;
              for (var itemIndex = 0; itemIndex < node.children.length && itemIndex < 200; itemIndex++) {
                if (state.truncated || Date.now() > state.deadline) {
                  state.truncated = true;
                  break;
                }
                var item = node.children[itemIndex];
                if (String(item.tagName || '').toLowerCase() !== 'li' || !visible(item)) continue;
                number++;
                emit(state, tag === 'ol' ? String(number) + '. ' : '- ');
                emitChildren(item, depth + 1, state);
                emit(state, '\n');
              }
              emit(state, '\n');
              return;
            }
            var isBlock = ['p','div','main','article','section','header','footer','aside','figure','figcaption','details','summary','dl','dt','dd'].includes(tag);
            if (isBlock) emit(state, '\n\n');
            emitChildren(node, depth, state);
            if (isBlock) emit(state, '\n\n');
          }
          function readableTarget() {
            var doc = activeDoc();
            var selectors = ['article','main','[role="main"]','.article','.post','.entry-content','.content'];
            var candidates = [];
            var seen = new Set();
            var deadline = Date.now() + 300;
            for (var selectorIndex = 0; selectorIndex < selectors.length && Date.now() <= deadline; selectorIndex++) {
              var matches;
              try { matches = pierceQuerySelectorAll(doc, selectors[selectorIndex], 40); } catch (_) { continue; }
              for (var index = 0; index < matches.length && index < 40 && candidates.length < 80; index++) {
                var item = matches[index];
                if (visible(item) && !seen.has(item)) {
                  seen.add(item);
                  candidates.push(item);
                }
              }
            }
            var best = null;
            var bestScore = -1;
            for (var candidateIndex = 0; candidateIndex < candidates.length && Date.now() <= deadline; candidateIndex++) {
              var score = visibleText(candidates[candidateIndex], 20000, 1000, deadline).length;
              if (score > bestScore) {
                best = candidates[candidateIndex];
                bestScore = score;
              }
            }
            return best || doc.body || doc.documentElement;
          }
          try {
            var value = (function() {
              $body
            })();
            return JSON.stringify({ ok: true, value: value === undefined ? null : value });
          } catch (error) {
            return JSON.stringify({
              ok: false,
              error: cleanInline(error && error.message ? error.message : 'SCRIPT_FAILED', 160)
            });
          }
        })();
        """.trimIndent()

    fun readable(offset: Int, maxChars: Int): String =
        """
        var doc = activeDoc();
        var target = readableTarget();
        if (!target || !visible(target)) throw new Error('TARGET_NOT_VISIBLE');
        var state = markdownState();
        emitMarkdown(target, 0, state);
        var markdown = cleanBlock(state.parts.join(''), MAX_DOCUMENT_CHARS);
        var total = markdown.length;
        var start = Math.min($offset, total);
        var end = Math.min(start + $maxChars, total);
        return {
          text: markdown.slice(start, end),
          text_length: total,
          returned_chars: end - start,
          offset: start,
          next_offset: end < total ? end : null,
          truncated: end < total || state.truncated,
          source_truncated: state.truncated,
          visited_nodes: state.visited,
          selector_used: selectorFor(target),
          language: cleanInline(doc.documentElement ? doc.documentElement.lang : '', 32) || null,
          canonical_url: (function() {
            var item = doc.querySelector('link[rel="canonical"]');
            return item ? absoluteUrl(item.getAttribute('href')) : null;
          })()
        };
        """.trimIndent()

    fun text(selector: String?, offset: Int, maxChars: Int, ref: String? = null): String {
        val selectorLiteral = selector?.let(JSONObject::quote) ?: "null"
        val refLiteral = ref?.let(JSONObject::quote) ?: "null"
        return """
        var doc = activeDoc();
        var selector = $selectorLiteral;
        var ref = $refLiteral;
        var target = null;
        if (ref) {
          target = lookupSomRef(ref);
        } else if (selector) {
          var matches = pierceQuerySelectorAll(doc, selector, 2000);
          for (var index = 0; index < matches.length && index < 2000; index++) {
            if (visible(matches[index])) { target = matches[index]; break; }
          }
        } else {
          target = doc.body || doc.documentElement;
        }
        if (!target || !visible(target)) throw new Error('TARGET_NOT_VISIBLE');
        var collected = collectVisibleText(target, MAX_DOCUMENT_CHARS, 12000);
        var value = collected.text;
        var total = value.length;
        var start = Math.min($offset, total);
        var end = Math.min(start + $maxChars, total);
        return {
          text: value.slice(start, end),
          text_length: total,
          returned_chars: end - start,
          offset: start,
          next_offset: end < total ? end : null,
          truncated: end < total || collected.truncated,
          source_truncated: collected.truncated,
          visited_nodes: collected.nodes,
          selector_used: selector || selectorFor(target)
        };
        """.trimIndent()
    }

    fun findElements(selector: String?, offset: Int = 0, maxItems: Int = 25): String {
        val clampedOffset = offset.coerceAtLeast(0)
        val clampedMax = maxItems.coerceIn(1, BrowserSomScripts.MAX_SOM_REFS)
        val selectorLiteral = JSONObject.quote(
            selector ?: "a,button,input,textarea,select,[role=\"button\"],[role=\"link\"],[contenteditable=\"true\"],[tabindex]"
        )
        return """
        var doc = activeDoc();
        var selector = $selectorLiteral;
        var matches = pierceQuerySelectorAll(doc, selector, 3000);
        var elements = [];
        var scanned = 0;
        var visibleTotal = 0;
        var deadline = Date.now() + 500;
        for (var index = 0; index < matches.length && index < 3000 && Date.now() <= deadline; index++) {
          scanned++;
          var el = matches[index];
          if (!visible(el)) continue;
          if (isInteractiveEl(el)) assignSomRef(el);
          if (visibleTotal >= $clampedOffset && elements.length < $clampedMax) {
            elements.push(describe(el, deadline));
          }
          visibleTotal++;
        }
        var nextOff = ($clampedOffset + elements.length) < visibleTotal ? ($clampedOffset + elements.length) : null;
        return {
          selector_used: selector,
          element_count: elements.length,
          total_matched: visibleTotal,
          offset: $clampedOffset,
          next_offset: nextOff,
          has_more: nextOff !== null,
          scanned_elements: scanned,
          truncated: scanned < matches.length || nextOff !== null,
          elements: elements
        };
        """.trimIndent()
    }

    fun click(selector: String?, x: Int?, y: Int?, ref: String? = null, prepareOnly: Boolean = false): String =
        targeted(ref, selector, x, y) +
            """
            target.scrollIntoView({ block: 'center', inline: 'center' });
            var rect = target.getBoundingClientRect();
            var cx = rect.left + rect.width / 2;
            var cy = rect.top + rect.height / 2;
            if (!$prepareOnly) {
              ['mousemove','mouseover','mousedown','mouseup'].forEach(function(kind) {
                target.dispatchEvent(new MouseEvent(kind, { bubbles: true, cancelable: true, clientX: cx, clientY: cy }));
              });
              target.click();
            }
            return { matched_element: describe(target), click_x: Math.round(cx), click_y: Math.round(cy) };
            """.trimIndent()

    fun type(
        selector: String?,
        x: Int?,
        y: Int?,
        text: String,
        submit: Boolean,
        ref: String? = null,
        clear: Boolean = true,
    ): String =
        targeted(ref, selector, x, y) +
            """
            if (!editable(target)) throw new Error('TARGET_NOT_EDITABLE');
            target.scrollIntoView({ block: 'center', inline: 'center' });
            target.focus();
            var value = ${JSONObject.quote(text)};
            var shouldClear = $clear;
            if (target.isContentEditable) {
              var doc = target.ownerDocument || document;
              var win = doc.defaultView || window;
              var sel = win.getSelection && win.getSelection();
              var range = doc.createRange();
              range.selectNodeContents(target);
              if (!shouldClear) range.collapse(false);
              if (sel) { sel.removeAllRanges(); sel.addRange(range); }
              var beforeText = String(target.textContent || '');
              var inserted = false;
              try {
                if (typeof doc.execCommand === 'function') {
                  if (shouldClear) doc.execCommand('delete', false, null);
                  inserted = !!doc.execCommand('insertText', false, value);
                }
              } catch (_) { inserted = false; }
              var afterExec = String(target.textContent || '');
              if (!inserted || (value.length > 0 && afterExec === beforeText && !(shouldClear && beforeText === value))) {
                target.textContent = shouldClear ? value : (beforeText + value);
                target.dispatchEvent(new InputEvent('beforeinput', { bubbles: true, cancelable: true, inputType: 'insertText', data: value }));
                target.dispatchEvent(new InputEvent('input', { bubbles: true, inputType: 'insertText', data: value }));
              }
            } else {
              var nextVal = shouldClear ? value : (String(target.value || '') + value);
              var prototype = target.tagName.toLowerCase() === 'textarea' ?
                window.HTMLTextAreaElement.prototype : window.HTMLInputElement.prototype;
              var setter = Object.getOwnPropertyDescriptor(prototype, 'value');
              if (setter && setter.set) setter.set.call(target, nextVal); else target.value = nextVal;
              target.dispatchEvent(new InputEvent('input', { bubbles: true, inputType: 'insertText', data: value }));
            }
            target.dispatchEvent(new Event('change', { bubbles: true }));
            if ($submit) {
              var form = target.form || target.closest('form');
              if (form && form.requestSubmit) form.requestSubmit();
              else target.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', bubbles: true }));
            }
            return { matched_element: describe(target), typed_chars: value.length, cleared: shouldClear, submitted: $submit };
            """.trimIndent()

    fun scroll(selector: String?, direction: String, amount: Int, ref: String? = null): String {
        val selectorLiteral = selector?.let(JSONObject::quote) ?: "null"
        val refLiteral = ref?.let(JSONObject::quote) ?: "null"
        val horizontal = direction == "left" || direction == "right"
        val signedDelta = if (direction == "up" || direction == "left") -amount else amount
        return """
        var doc = activeDoc();
        var win = activeWin();
        var selector = $selectorLiteral;
        var ref = $refLiteral;
        var target = null;
        if (ref) {
          target = lookupSomRef(ref);
        } else if (selector) {
          target = pierceQuerySelector(doc, selector);
        } else {
          target = doc.scrollingElement || doc.documentElement;
        }
        if (!target || ((selector || ref) && !visible(target))) throw new Error('TARGET_NOT_VISIBLE');
        var horizontal = $horizontal;
        var delta = $signedDelta;
        var documentTarget = target === doc.scrollingElement || target === doc.documentElement || target === doc.body;
        var before = horizontal
          ? (documentTarget ? (win.scrollX || 0) : target.scrollLeft)
          : (documentTarget ? (win.scrollY || 0) : target.scrollTop);
        var dx = horizontal ? delta : 0;
        var dy = horizontal ? 0 : delta;
        if (documentTarget) win.scrollBy(dx, dy); else target.scrollBy(dx, dy);
        var after = horizontal
          ? (documentTarget ? (win.scrollX || 0) : target.scrollLeft)
          : (documentTarget ? (win.scrollY || 0) : target.scrollTop);
        return {
          selector_used: selector || selectorFor(target),
          direction: ${JSONObject.quote(direction)}, amount: $amount, axis: horizontal ? 'x' : 'y', before: before, after: after
        };
        """.trimIndent()
    }

    fun pageInfo(): String =
        """
        var doc = activeDoc();
        var win = activeWin();
        var canonical = doc.querySelector('link[rel="canonical"]');
        return {
          viewport_width: win.innerWidth,
          viewport_height: win.innerHeight,
          content_width: Math.min(200000, Math.max(doc.body ? doc.body.scrollWidth : 0, doc.documentElement ? doc.documentElement.scrollWidth : 0)),
          content_height: Math.min(200000, Math.max(doc.body ? doc.body.scrollHeight : 0, doc.documentElement ? doc.documentElement.scrollHeight : 0)),
          scroll_x: win.scrollX || 0,
          scroll_y: win.scrollY || 0,
          active_frame: window.__nexoActiveFrame ? window.__nexoActiveFrame.label : 'top',
          language: cleanInline(doc.documentElement ? doc.documentElement.lang : '', 32) || null,
          canonical_url: canonical ? absoluteUrl(canonical.getAttribute('href')) : null
        };
        """.trimIndent()

    fun selectorState(selector: String, state: String = "visible"): String =
        """
        var doc = activeDoc();
        var matches = pierceQuerySelectorAll(doc, ${JSONObject.quote(selector)}, 2000);
        var attached = matches.length > 0;
        var visibleTarget = null;
        for (var index = 0; index < matches.length && index < 2000; index++) {
          if (visible(matches[index])) { visibleTarget = matches[index]; break; }
        }
        var wantState = ${JSONObject.quote(state)};
        var matched = wantState === 'attached' ? attached : (wantState === 'hidden' ? !visibleTarget : !!visibleTarget);
        return {
          found: matched,
          attached: attached,
          visible: !!visibleTarget,
          hidden: !visibleTarget,
          state: wantState,
          enabled: visibleTarget ? enabled(visibleTarget) : false
        };
        """.trimIndent()

    private fun targeted(ref: String?, selector: String?, x: Int?, y: Int?): String {
        val refLiteral = ref?.let(JSONObject::quote) ?: "null"
        val selectorLiteral = selector?.let(JSONObject::quote) ?: "null"
        val xLiteral = x?.toString() ?: "null"
        val yLiteral = y?.toString() ?: "null"
        return "var target = resolveTarget($refLiteral, $selectorLiteral, $xLiteral, $yLiteral);\n"
    }
}
