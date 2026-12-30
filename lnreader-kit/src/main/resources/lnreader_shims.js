(function (global) {
  'use strict';

  // --- Timers (no-op / immediate microtask fallback for QuickJS) ---
  var __nextTimerId = 1;
  global.setTimeout = function (fn) {
    var id = __nextTimerId++;
    var args = Array.prototype.slice.call(arguments, 2);
    if (typeof fn === 'function') {
      Promise.resolve().then(function () {
        fn.apply(null, args);
      });
    }
    return id;
  };
  global.clearTimeout = function () {};

  // --- Console ---
  global.console = {
    log: function () {},
    info: function () {},
    warn: function () {},
    error: function () {},
    debug: function () {},
  };

  // --- Lightweight Intl Shim ---
  if (typeof global.Intl === 'undefined') {
    global.Intl = {
      DateTimeFormat: function (locale, options) {
        if (!(this instanceof global.Intl.DateTimeFormat)) {
          return new global.Intl.DateTimeFormat(locale, options);
        }
        this.locale = locale || 'en-US';
        this.options = options || {};
      },
      NumberFormat: function (locale, options) {
        if (!(this instanceof global.Intl.NumberFormat)) {
          return new global.Intl.NumberFormat(locale, options);
        }
        this.locale = locale || 'en-US';
        this.options = options || {};
      },
      Collator: function () {
        if (!(this instanceof global.Intl.Collator)) {
          return new global.Intl.Collator();
        }
      },
    };
    global.Intl.DateTimeFormat.prototype.format = function (date) {
      return new Date(date).toISOString();
    };
    global.Intl.DateTimeFormat.prototype.resolvedOptions = function () {
      return { locale: this.locale, timeZone: 'UTC' };
    };
    global.Intl.NumberFormat.prototype.format = function (num) {
      return String(num);
    };
    global.Intl.Collator.prototype.compare = function (a, b) {
      return String(a).localeCompare(String(b));
    };
  }

  // --- Base64 & Text Encoding ---
  global.btoa = function (str) {
    return String(__cryptoBridge.encodeBase64(String(str)));
  };

  global.atob = function (str) {
    return String(__cryptoBridge.decodeBase64(String(str)));
  };

  global.TextEncoder = function () {};
  global.TextEncoder.prototype.encode = function (str) {
    return String(__cryptoBridge.encodeBase64(String(str || '')));
  };

  global.TextDecoder = function (encoding) {
    this.encoding = encoding || 'utf-8';
  };
  global.TextDecoder.prototype.decode = function (bytesOrBase64) {
    if (!bytesOrBase64) return '';
    if (typeof bytesOrBase64 === 'string') {
      return String(__cryptoBridge.decodeBase64WithEncoding(bytesOrBase64, this.encoding));
    }
    return String(bytesOrBase64);
  };

  global.Buffer = {
    from: function (input) {
      var data = input;
      return {
        toString: function (outEnc) {
          if (typeof data === 'string') {
            if (outEnc === 'base64') return global.btoa(data);
            return data;
          }
          return String(data || '');
        },
      };
    },
  };

  // --- URL & URLSearchParams ---
  global.URLSearchParams = function (init) {
    this._entries = [];
    if (typeof init === 'string') {
      var q = init.charAt(0) === '?' ? init.slice(1) : init;
      if (q) {
        var pairs = q.split('&');
        for (var i = 0; i < pairs.length; i++) {
          var idx = pairs[i].indexOf('=');
          if (idx === -1) {
            this._entries.push([decodeURIComponent(pairs[i]), '']);
          } else {
            this._entries.push([
              decodeURIComponent(pairs[i].slice(0, idx).replace(/\+/g, ' ')),
              decodeURIComponent(pairs[i].slice(idx + 1).replace(/\+/g, ' ')),
            ]);
          }
        }
      }
    } else if (init && typeof init === 'object') {
      var keys = Object.keys(init);
      for (var j = 0; j < keys.length; j++) {
        this._entries.push([keys[j], String(init[keys[j]])]);
      }
    }
  };

  global.URLSearchParams.prototype.append = function (k, v) {
    this._entries.push([String(k), String(v)]);
  };

  global.URLSearchParams.prototype.set = function (k, v) {
    var key = String(k);
    this.delete(key);
    this._entries.push([key, String(v)]);
  };

  global.URLSearchParams.prototype.get = function (k) {
    var key = String(k);
    for (var i = 0; i < this._entries.length; i++) {
      if (this._entries[i][0] === key) return this._entries[i][1];
    }
    return null;
  };

  global.URLSearchParams.prototype.getAll = function (k) {
    var key = String(k);
    var res = [];
    for (var i = 0; i < this._entries.length; i++) {
      if (this._entries[i][0] === key) res.push(this._entries[i][1]);
    }
    return res;
  };

  global.URLSearchParams.prototype.has = function (k) {
    return this.get(k) !== null;
  };

  global.URLSearchParams.prototype.delete = function (k) {
    var key = String(k);
    this._entries = this._entries.filter(function (e) { return e[0] !== key; });
  };

  global.URLSearchParams.prototype.toString = function () {
    return this._entries
      .map(function (e) {
        return encodeURIComponent(e[0]) + '=' + encodeURIComponent(e[1]);
      })
      .join('&');
  };

  global.URL = function (urlStr, base) {
    var raw = String(urlStr);
    if (base && !/^[a-zA-Z][a-zA-Z0-9+.-]*:/.test(raw)) {
      var b = String(base).replace(/\/+$/, '');
      if (raw.charAt(0) === '/') {
        var mBase = b.match(/^([a-zA-Z][a-zA-Z0-9+.-]*:\/\/[^\/]+)/);
        raw = (mBase ? mBase[1] : b) + raw;
      } else {
        raw = b + '/' + raw;
      }
    }
    var m = raw.match(/^([a-zA-Z][a-zA-Z0-9+.-]*:)\/\/([^\/?#]+)([^?#]*)(\?[^#]*)?(#.*)?$/);
    this.href = raw;
    this.protocol = m ? m[1] : 'https:';
    this.host = m ? m[2] : '';
    var hostParts = this.host.split(':');
    this.hostname = hostParts[0] || '';
    this.port = hostParts[1] || '';
    this.origin = this.protocol + '//' + this.host;
    this.pathname = (m && m[3]) ? m[3] : '/';
    this.search = (m && m[4]) ? m[4] : '';
    this.hash = (m && m[5]) ? m[5] : '';
    this.searchParams = new global.URLSearchParams(this.search);
  };

  global.URL.prototype.toString = function () {
    var qs = this.searchParams.toString();
    var searchPart = qs ? '?' + qs : '';
    return this.origin + this.pathname + searchPart + this.hash;
  };

  // --- Headers & FormData ---
  global.Headers = function (init) {
    this._map = {};
    if (init && typeof init === 'object') {
      var keys = Object.keys(init);
      for (var i = 0; i < keys.length; i++) {
        this.set(keys[i], init[keys[i]]);
      }
    }
  };
  global.Headers.prototype.set = function (k, v) {
    this._map[String(k).toLowerCase()] = String(v);
  };
  global.Headers.prototype.append = function (k, v) {
    var key = String(k).toLowerCase();
    if (Object.prototype.hasOwnProperty.call(this._map, key)) {
      this._map[key] = this._map[key] + ', ' + String(v);
    } else {
      this._map[key] = String(v);
    }
  };
  global.Headers.prototype.get = function (k) {
    var val = this._map[String(k).toLowerCase()];
    return val === undefined ? null : val;
  };
  global.Headers.prototype.has = function (k) {
    return Object.prototype.hasOwnProperty.call(this._map, String(k).toLowerCase());
  };
  global.Headers.prototype.delete = function (k) {
    delete this._map[String(k).toLowerCase()];
  };

  global.FormData = function () {
    this._entries = [];
  };
  global.FormData.prototype.append = function (k, v) {
    this._entries.push([String(k), String(v)]);
  };
  global.FormData.prototype.set = function (k, v) {
    var key = String(k);
    this._entries = this._entries.filter(function (e) { return e[0] !== key; });
    this._entries.push([key, String(v)]);
  };

  // --- Fetch & @libs/fetch ---
  function normalizeHeaders(headersObj) {
    var out = {};
    if (!headersObj) return out;
    if (headersObj._map) {
      var mKeys = Object.keys(headersObj._map);
      for (var i = 0; i < mKeys.length; i++) {
        out[mKeys[i]] = String(headersObj._map[mKeys[i]]);
      }
      return out;
    }
    var keys = Object.keys(headersObj);
    for (var j = 0; j < keys.length; j++) {
      if (headersObj[keys[j]] !== undefined && headersObj[keys[j]] !== null) {
        out[keys[j]] = String(headersObj[keys[j]]);
      }
    }
    return out;
  }

  function makeResponseWrapper(resp) {
    var respHeaders = new global.Headers(resp.headers || {});
    return {
      status: Number(resp.status),
      statusText: String(resp.statusText || ''),
      ok: Boolean(resp.ok),
      url: String(resp.url || ''),
      headers: respHeaders,
      text: function () {
        return Promise.resolve(String(__cryptoBridge.decodeBase64WithEncoding(resp.bodyBase64, 'utf-8')));
      },
      json: function () {
        var txt = String(__cryptoBridge.decodeBase64WithEncoding(resp.bodyBase64, 'utf-8'));
        return Promise.resolve(JSON.parse(txt));
      },
      arrayBuffer: function () {
        return Promise.resolve(resp.bodyBase64);
      },
    };
  }

  function executeFetch(url, init) {
    var method = (init && init.method) ? String(init.method) : 'GET';
    var headers = normalizeHeaders(init && init.headers);
    var bodyStr = '';
    var hasBody = false;
    var formEntries = null;
    var isMultipart = false;

    if (init && init.body !== undefined && init.body !== null) {
      if (init.body instanceof global.FormData) {
        formEntries = init.body._entries;
        isMultipart = true;
      } else if (init.body instanceof global.URLSearchParams) {
        bodyStr = init.body.toString();
        hasBody = true;
        if (!headers['Content-Type'] && !headers['content-type']) {
          headers['Content-Type'] = 'application/x-www-form-urlencoded';
        }
      } else {
        bodyStr = String(init.body);
        hasBody = true;
      }
    }

    return __fetchBridge.execute(
      String(url),
      method,
      JSON.stringify(headers),
      hasBody ? bodyStr : '',
      hasBody,
      formEntries ? JSON.stringify(formEntries) : '',
      isMultipart
    ).then(function (respJson) {
      return JSON.parse(respJson);
    });
  }

  global.fetch = function (url, init) {
    return executeFetch(url, init).then(makeResponseWrapper);
  };

  var fetchLib = {
    fetchApi: function (url, init) {
      return global.fetch(url, init);
    },
    fetchText: function (url, init, encoding) {
      return executeFetch(url, init).then(function (resp) {
        if (!resp.ok) return '';
        return String(__cryptoBridge.decodeBase64WithEncoding(resp.bodyBase64, encoding || 'utf-8'));
      }).catch(function () {
        return '';
      });
    },
    fetchFile: function (url, init) {
      return executeFetch(url, init).then(function (resp) {
        if (!resp.ok) return '';
        return String(resp.bodyBase64 || '');
      }).catch(function () {
        return '';
      });
    },
    fetchViaWebview: function (url, options) {
      if (typeof __fetchBridge.fetchViaWebview !== 'function') {
        return Promise.resolve({ ok: false, url: String(url || ''), html: '', title: '' });
      }
      return __fetchBridge.fetchViaWebview(
        String(url || ''),
        JSON.stringify(options || {})
      ).then(function (resJson) {
        return JSON.parse(resJson);
      });
    },
    fetchProto: function () {
      return Promise.reject(new Error('fetchProto is not supported in lnreader-kit'));
    },
  };

  // --- Cheerio Shim (backed by handle-based Jsoup __cheerioBridge) ---
  function wrapDomNode(elId) {
    var node = {
      _isDomNode: true,
      _id: Number(elId),
      type: 'tag',
    };
    Object.defineProperty(node, 'name', {
      get: function () {
        return String(__cheerioBridge.tagName(node._id));
      },
    });
    Object.defineProperty(node, 'attribs', {
      get: function () {
        return JSON.parse(String(__cheerioBridge.attrsJson(node._id)));
      },
    });
    return node;
  }

  function toIdList(raw) {
    var list = [];
    if (!raw && raw !== 0) return list;
    if (typeof raw === 'number') return [raw];
    if (Array.isArray(raw)) {
      for (var a = 0; a < raw.length; a++) {
        var item = raw[a];
        if (typeof item === 'number') list.push(item);
        else if (item && item._isDomNode) list.push(item._id);
      }
      return list;
    }
    if (raw._isCheerio) {
      for (var i = 0; i < raw.length; i++) {
        list.push(raw[i]._id);
      }
      return list;
    }
    if (raw._isDomNode) {
      list.push(raw._id);
      return list;
    }
    return list;
  }

  function parseIdArray(jsonStr) {
    var parsed = JSON.parse(String(jsonStr || '[]'));
    return Array.isArray(parsed) ? parsed : [];
  }

  function wrapElements(idsOrJson, prevObject) {
    var ids = typeof idsOrJson === 'string' ? parseIdArray(idsOrJson) : toIdList(idsOrJson);
    var idsJson = JSON.stringify(ids);
    var wrappedArr = ids.map(wrapDomNode);

    var obj = {
      _isCheerio: true,
      _prevObject: prevObject || null,
      length: wrappedArr.length,
    };
    for (var i = 0; i < wrappedArr.length; i++) {
      obj[i] = wrappedArr[i];
    }

    obj.end = function () {
      return obj._prevObject || wrapElements([]);
    };

    obj.get = function (idx) {
      if (idx === undefined) return wrappedArr.slice();
      var n = Number(idx);
      if (n < 0) n = wrappedArr.length + n;
      return wrappedArr[n];
    };

    obj.toArray = function () {
      return wrappedArr.slice();
    };

    obj.find = function (selector) {
      return wrapElements(__cheerioBridge.find(idsJson, String(selector)), obj);
    };

    obj.text = function () {
      return String(__cheerioBridge.text(idsJson));
    };

    obj.html = function () {
      var res = __cheerioBridge.html(idsJson);
      return res === null || res === undefined ? null : String(res);
    };

    obj.attr = function (name, value) {
      if (value !== undefined) {
        __cheerioBridge.setAttr(idsJson, String(name), String(value));
        return obj;
      }
      var res = __cheerioBridge.attr(idsJson, String(name));
      return res === null || res === undefined ? undefined : String(res);
    };

    obj.removeAttr = function (name) {
      __cheerioBridge.removeAttr(idsJson, String(name));
      return obj;
    };

    obj.prop = function (name) {
      return obj.attr(name);
    };

    obj.val = function () {
      return obj.attr('value') || '';
    };

    obj.data = function (name) {
      return obj.attr('data-' + String(name));
    };

    obj.hasClass = function (cls) {
      return Boolean(__cheerioBridge.hasClass(idsJson, String(cls)));
    };

    obj.addClass = function (cls) {
      __cheerioBridge.addClass(idsJson, String(cls));
      return obj;
    };

    obj.removeClass = function (cls) {
      __cheerioBridge.removeClass(idsJson, String(cls));
      return obj;
    };

    obj.each = function (fn) {
      for (var k = 0; k < wrappedArr.length; k++) {
        var ret = fn.call(wrappedArr[k], k, wrappedArr[k]);
        if (ret === false) break;
      }
      return obj;
    };

    obj.map = function (fn) {
      var mapped = [];
      for (var k = 0; k < wrappedArr.length; k++) {
        var val = fn.call(wrappedArr[k], k, wrappedArr[k]);
        if (val !== null && val !== undefined) {
          if (Array.isArray(val)) {
            for (var m = 0; m < val.length; m++) mapped.push(val[m]);
          } else {
            mapped.push(val);
          }
        }
      }
      return {
        get: function () { return mapped; },
        toArray: function () { return mapped; },
        length: mapped.length,
      };
    };

    obj.first = function () {
      return wrapElements(ids.length > 0 ? [ids[0]] : [], obj);
    };

    obj.last = function () {
      return wrapElements(ids.length > 0 ? [ids[ids.length - 1]] : [], obj);
    };

    obj.eq = function (idx) {
      var n = Number(idx);
      if (n < 0) n = ids.length + n;
      return wrapElements(n >= 0 && n < ids.length ? [ids[n]] : [], obj);
    };

    obj.slice = function (start, end) {
      return wrapElements(ids.slice(start, end), obj);
    };

    obj.parent = function (sel) {
      return wrapElements(__cheerioBridge.parent(idsJson, sel || ''), obj);
    };

    obj.parents = function (sel) {
      return wrapElements(__cheerioBridge.parents(idsJson, sel || ''), obj);
    };

    obj.closest = function (sel) {
      return wrapElements(__cheerioBridge.closest(idsJson, String(sel)), obj);
    };

    obj.children = function (sel) {
      return wrapElements(__cheerioBridge.children(idsJson, sel || ''), obj);
    };

    obj.next = function (sel) {
      return wrapElements(__cheerioBridge.next(idsJson, sel || ''), obj);
    };

    obj.prev = function (sel) {
      return wrapElements(__cheerioBridge.prev(idsJson, sel || ''), obj);
    };

    obj.siblings = function (sel) {
      return wrapElements(__cheerioBridge.siblings(idsJson, sel || ''), obj);
    };

    obj.filter = function (selOrFn) {
      if (typeof selOrFn === 'function') {
        var filtered = [];
        for (var k = 0; k < wrappedArr.length; k++) {
          if (selOrFn.call(wrappedArr[k], k, wrappedArr[k])) filtered.push(ids[k]);
        }
        return wrapElements(filtered, obj);
      }
      return wrapElements(__cheerioBridge.filter(idsJson, String(selOrFn)), obj);
    };

    obj.not = function (sel) {
      return wrapElements(__cheerioBridge.not(idsJson, String(sel)), obj);
    };

    obj.is = function (sel) {
      return Boolean(__cheerioBridge.isMatch(idsJson, String(sel)));
    };

    obj.remove = function (sel) {
      __cheerioBridge.remove(idsJson, sel || '');
      return obj;
    };

    obj.empty = function () {
      __cheerioBridge.empty(idsJson);
      return obj;
    };

    obj.append = function (html) {
      __cheerioBridge.append(idsJson, String(html));
      return obj;
    };

    obj.prepend = function (html) {
      __cheerioBridge.prepend(idsJson, String(html));
      return obj;
    };

    obj.after = function (html) {
      __cheerioBridge.after(idsJson, String(html));
      return obj;
    };

    obj.before = function (html) {
      __cheerioBridge.before(idsJson, String(html));
      return obj;
    };

    obj.replaceWith = function (html) {
      __cheerioBridge.replaceWith(idsJson, String(html));
      return obj;
    };

    obj.clone = function () {
      return wrapElements(__cheerioBridge.clone(idsJson));
    };

    return obj;
  }

  var cheerioLib = {
    load: function (html) {
      var docId = Number(__cheerioBridge.parseDocument(String(html || '')));
      var $ = function (selectorOrEl, context) {
        if (!selectorOrEl) return wrapElements([]);
        if (typeof selectorOrEl === 'string') {
          var trimmed = selectorOrEl.trim();
          if (trimmed.charAt(0) === '<') {
            return wrapElements(__cheerioBridge.parseFragment(trimmed));
          }
          if (context) {
            return wrapElements(__cheerioBridge.find(JSON.stringify(toIdList(context)), trimmed));
          }
          return wrapElements(__cheerioBridge.select(docId, trimmed));
        }
        return wrapElements(selectorOrEl);
      };

      $.html = function (el) {
        if (el !== undefined) {
          return String(__cheerioBridge.outerHtml(JSON.stringify(toIdList(el))));
        }
        return String(__cheerioBridge.docOuterHtml(docId));
      };

      $.text = function (el) {
        if (el !== undefined) {
          return String(__cheerioBridge.text(JSON.stringify(toIdList(el))));
        }
        return String(__cheerioBridge.docText(docId));
      };

      $.root = function () {
        return wrapElements([docId]);
      };

      return $;
    },
  };

  // --- dayjs Shim ---
  var MONTHS_LONG = [
    'January', 'February', 'March', 'April', 'May', 'June',
    'July', 'August', 'September', 'October', 'November', 'December',
  ];
  function pad2(n) {
    return n < 10 ? '0' + n : String(n);
  }
  function DayjsWrapper(date) {
    this._d = date instanceof Date ? new Date(date.getTime()) : new Date(date);
  }
  DayjsWrapper.prototype.isValid = function () {
    return !isNaN(this._d.getTime());
  };
  DayjsWrapper.prototype.valueOf = function () {
    return this._d.getTime();
  };
  DayjsWrapper.prototype.unix = function () {
    return Math.floor(this._d.getTime() / 1000);
  };
  DayjsWrapper.prototype.toISOString = function () {
    return this.isValid() ? this._d.toISOString() : 'Invalid Date';
  };
  DayjsWrapper.prototype.subtract = function (amount, unit) {
    var d = new Date(this._d.getTime());
    var n = Number(amount) || 0;
    var u = String(unit || '').toLowerCase();
    if (u.indexOf('second') === 0) d.setSeconds(d.getSeconds() - n);
    else if (u.indexOf('minute') === 0) d.setMinutes(d.getMinutes() - n);
    else if (u.indexOf('hour') === 0) d.setHours(d.getHours() - n);
    else if (u.indexOf('day') === 0) d.setDate(d.getDate() - n);
    else if (u.indexOf('week') === 0) d.setDate(d.getDate() - n * 7);
    else if (u.indexOf('month') === 0) d.setMonth(d.getMonth() - n);
    else if (u.indexOf('year') === 0) d.setFullYear(d.getFullYear() - n);
    return new DayjsWrapper(d);
  };
  DayjsWrapper.prototype.add = function (amount, unit) {
    return this.subtract(-Number(amount), unit);
  };
  DayjsWrapper.prototype.format = function (fmt) {
    if (!this.isValid()) return 'Invalid Date';
    var d = this._d;
    if (!fmt) return d.toISOString();
    if (fmt === 'LL') {
      return MONTHS_LONG[d.getMonth()] + ' ' + d.getDate() + ', ' + d.getFullYear();
    }
    return String(fmt)
      .replace(/YYYY/g, String(d.getFullYear()))
      .replace(/MMMM/g, MONTHS_LONG[d.getMonth()])
      .replace(/MM/g, pad2(d.getMonth() + 1))
      .replace(/DD/g, pad2(d.getDate()))
      .replace(/HH/g, pad2(d.getHours()))
      .replace(/mm/g, pad2(d.getMinutes()))
      .replace(/ss/g, pad2(d.getSeconds()));
  };

  function dayjs(input) {
    if (input === undefined || input === null) return new DayjsWrapper(new Date());
    if (input instanceof DayjsWrapper) return new DayjsWrapper(input._d);
    return new DayjsWrapper(new Date(input));
  }
  dayjs.extend = function () {};

  // --- urlencode Shim ---
  var urlencodeLib = {
    encode: function (str) {
      return String(__cryptoBridge.urlEncode(String(str || '')));
    },
    decode: function (str) {
      return String(__cryptoBridge.urlDecode(String(str || '')));
    },
    stringify: function (obj) {
      if (!obj || typeof obj !== 'object') return '';
      return Object.keys(obj)
        .map(function (k) {
          return urlencodeLib.encode(k) + '=' + urlencodeLib.encode(obj[k]);
        })
        .join('&');
    },
    parse: function (str) {
      var out = {};
      var params = new global.URLSearchParams(String(str || ''));
      for (var i = 0; i < params._entries.length; i++) {
        out[params._entries[i][0]] = params._entries[i][1];
      }
      return out;
    },
  };

  // --- htmlparser2 Shim ---
  var htmlparser2Lib = {
    Parser: function (handler) {
      this._handler = handler || {};
      this._buffer = '';
    },
  };
  htmlparser2Lib.Parser.prototype.write = function (chunk) {
    this._buffer += String(chunk || '');
  };
  htmlparser2Lib.Parser.prototype.end = function () {
    var events = JSON.parse(String(__cheerioBridge.walkHtml(this._buffer)));
    for (var i = 0; i < events.length; i++) {
      var ev = events[i];
      var type = ev[0];
      if (type === 'open' && this._handler.onopentag) {
        this._handler.onopentag(ev[1], ev[2] || {});
      } else if (type === 'text' && this._handler.ontext) {
        this._handler.ontext(ev[2]);
      } else if (type === 'close' && this._handler.onclosetag) {
        this._handler.onclosetag(ev[1], false);
      }
    }
    if (this._handler.onend) {
      this._handler.onend();
    }
  };

  // --- @libs/* Shims ---
  var novelStatusLib = {
    NovelStatus: {
      Unknown: 'Unknown',
      Ongoing: 'Ongoing',
      Completed: 'Completed',
      Licensed: 'Licensed',
      PublishingFinished: 'Publishing Finished',
      Cancelled: 'Cancelled',
      OnHiatus: 'On Hiatus',
      STUB: 'STUB',
      Inactive: 'Inactive',
    },
  };

  var filterInputsLib = {
    FilterTypes: {
      TextInput: 'Text',
      Picker: 'Picker',
      CheckboxGroup: 'Checkbox',
      Switch: 'Switch',
      ExcludableCheckboxGroup: 'XCheckbox',
      MultiText: 'MultiText',
    },
  };

  var storageLib = {
    storage: {
      set: function (key, value, expires) {
        var expMillis = -1;
        if (expires instanceof Date) expMillis = expires.getTime();
        else if (typeof expires === 'number') expMillis = expires;
        __storageBridge.set(String(key), JSON.stringify(value === undefined ? null : value), expMillis);
      },
      get: function (key, raw) {
        var res = __storageBridge.get(String(key), Boolean(raw));
        if (res === null || res === undefined) return undefined;
        return JSON.parse(String(res));
      },
      getAllKeys: function () {
        return JSON.parse(String(__storageBridge.getAllKeys()));
      },
      delete: function (key) {
        __storageBridge.delete(String(key));
      },
      clearAll: function () {
        __storageBridge.clearAll();
      },
    },
    localStorage: {
      get: function () {
        var raw = __storageBridge.getLocalStorage();
        return raw ? JSON.parse(String(raw)) : undefined;
      },
    },
    sessionStorage: {
      get: function () {
        var raw = __storageBridge.getSessionStorage();
        return raw ? JSON.parse(String(raw)) : undefined;
      },
    },
  };

  var isAbsoluteUrlLib = {
    isUrlAbsolute: function (url) {
      if (!url) return false;
      if (url.indexOf('//') === 0) return true;
      if (url.indexOf('://') === -1) return false;
      if (url.indexOf('.') === -1) return false;
      if (url.indexOf('/') === -1) return false;
      if (url.indexOf(':') > url.indexOf('/')) return false;
      return url.indexOf('://') < url.indexOf('.');
    },
  };

  var defaultCoverLib = {
    defaultCover: 'https://github.com/lnreader/lnreader-plugins/blob/master/public/static/coverNotAvailable.webp?raw=true',
  };

  var PluginError = {
    Captcha: 'Captcha error, please open in webview',
    Cloudflare: 'Cloudflare is blocking requests. Try again later.',
    RateLimited: 'Too many requests (429). Please try again later.',
    NotFound: 'Content not found (404), it may have been removed from this source.',
    NovelNotFound: 'Novel not found (404), it may have been removed from this source.',
    ChapterNotFound: 'Chapter not found (404), it may have been removed from this source.',
    AuthRequired: 'Authentication required. Please log in via WebView.',
    EmptyContent: 'No readable content was found.',
    InvalidResponse: 'Invalid response from source.',
    NetworkError: 'Could not reach site, please try to open in webview.',
  };

  var pluginErrorLib = {
    PluginError: PluginError,
    createPluginError: function (code, opts) {
      var err = new Error((opts && opts.message) || PluginError[code] || String(code));
      err.code = code;
      err.isPluginError = true;
      return err;
    },
    httpError: function (status) {
      var err = new Error('HTTP ' + status);
      err.status = status;
      err.isPluginError = true;
      return err;
    },
    checkResponse: function (res) {
      if (!res || !res.ok) {
        throw pluginErrorLib.httpError(res ? res.status : 0);
      }
      return res;
    },
    isChallengeHtml: function (html) {
      if (!html) return false;
      return html.indexOf('cf-browser-verification') !== -1 ||
        html.indexOf('Just a moment...') !== -1;
    },
    assertNoChallenge: function (html) {
      if (pluginErrorLib.isChallengeHtml(html)) {
        throw pluginErrorLib.createPluginError('Cloudflare');
      }
    },
    isPluginError: function (err) {
      return Boolean(err && err.isPluginError);
    },
  };

  function bytesToBase64(bytes) {
    if (!bytes) return '';
    if (typeof bytes === 'string') return global.btoa(bytes);
    var out = '';
    var len = bytes.length || 0;
    for (var i = 0; i < len; i++) {
      out += String.fromCharCode(bytes[i] & 0xff);
    }
    return String(__cryptoBridge.encodeLatin1Base64(out));
  }

  function base64ToUint8Array(b64) {
    var arr = JSON.parse(String(__cryptoBridge.decodeBase64ToByteList(String(b64 || ''))));
    if (typeof Uint8Array !== 'undefined') {
      return new Uint8Array(arr);
    }
    return arr;
  }

  var aesLib = {
    gcm: function (key, iv) {
      var keyB64 = bytesToBase64(key);
      var ivB64 = bytesToBase64(iv);
      return {
        encrypt: function (plain) {
          var cipherB64 = String(__cryptoBridge.aesGcmEncryptBase64(bytesToBase64(plain), keyB64, ivB64));
          return base64ToUint8Array(cipherB64);
        },
        decrypt: function (cipher) {
          var plainB64 = String(__cryptoBridge.aesGcmDecryptBase64(bytesToBase64(cipher), keyB64, ivB64));
          return base64ToUint8Array(plainB64);
        },
      };
    },
  };

  var utilsLib = {
    utf8ToBytes: function (str) {
      var b64 = String(__cryptoBridge.encodeBase64(String(str || '')));
      return base64ToUint8Array(b64);
    },
    bytesToUtf8: function (bytes) {
      var b64 = bytesToBase64(bytes);
      return String(__cryptoBridge.decodeBase64(b64));
    },
  };

  // --- CommonJS Module Registry ---
  var __modules = {
    '@libs/fetch': fetchLib,
    'cheerio': cheerioLib,
    '@libs/novelStatus': novelStatusLib,
    '@libs/filterInputs': filterInputsLib,
    '@libs/storage': storageLib,
    '@libs/isAbsoluteUrl': isAbsoluteUrlLib,
    '@libs/defaultCover': defaultCoverLib,
    '@libs/pluginError': pluginErrorLib,
    '@libs/aes': aesLib,
    '@libs/utils': utilsLib,
    'dayjs': dayjs,
    'urlencode': urlencodeLib,
    'htmlparser2': htmlparser2Lib,
  };

  global.require = function (name) {
    if (Object.prototype.hasOwnProperty.call(__modules, name)) {
      return __modules[name];
    }
    throw new Error('Cannot find module: ' + name);
  };
})(globalThis);
