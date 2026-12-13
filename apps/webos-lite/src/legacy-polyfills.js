/* TiagoTV liviano, legacy page only (tools/legacy.mjs): what Android
   WebViews older than Chrome 45 lack and the ES5 bundle (or Babel's
   helpers) calls. Chrome 48 (ViewSonic M2e) has them all; Android 6's
   emulator WebView (Chrome 44) does not. Runs before polyfills.js. ES5. */
(function () {
    function define(target, name, value) {
        if (typeof target[name] !== 'function') {
            Object.defineProperty(target, name, {
                value: value,
                configurable: true,
                writable: true,
                enumerable: false
            });
        }
    }
    function toLength(value) {
        var number = Math.floor(Number(value)) || 0;
        return Math.min(Math.max(number, 0), 9007199254740991);
    }
    function toIndex(value, length) {
        var number = Math.floor(Number(value)) || 0;
        return number < 0 ? Math.max(length + number, 0) : Math.min(number, length);
    }
    define(Array, 'from', function (items, mapFn, thisArg) {
        if (items == null) {
            throw new TypeError('Array.from requires an array-like object');
        }
        var source = Object(items);
        var values = [];
        var iterator = typeof Symbol === 'function' && Symbol.iterator && source[Symbol.iterator];
        if (typeof iterator === 'function') {
            var cursor = iterator.call(source);
            for (var step = cursor.next(); !step.done; step = cursor.next()) {
                values.push(step.value);
            }
        } else {
            for (var i = 0, length = toLength(source.length); i < length; i++) {
                values.push(source[i]);
            }
        }
        return typeof mapFn === 'function'
            ? values.map(function (value, index) {
                  return mapFn.call(thisArg, value, index);
              })
            : values;
    });
    define(Array.prototype, 'findIndex', function (predicate, thisArg) {
        var list = Object(this);
        for (var i = 0, length = toLength(list.length); i < length; i++) {
            if (predicate.call(thisArg, list[i], i, list)) {
                return i;
            }
        }
        return -1;
    });
    define(Array.prototype, 'find', function (predicate, thisArg) {
        var index = Array.prototype.findIndex.call(this, predicate, thisArg);
        return index < 0 ? undefined : this[index];
    });
    define(Array.prototype, 'fill', function (value, start, end) {
        var list = Object(this);
        var length = toLength(list.length);
        var to = end === undefined ? length : toIndex(end, length);
        for (var i = toIndex(start, length); i < to; i++) {
            list[i] = value;
        }
        return list;
    });
})();
