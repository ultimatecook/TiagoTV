/* The Android smoke run with --legacy (index-legacy.html): on top of
   chrome53-shim.js, removes what an Android 6 WebView (Chrome 44–48)
   lacks, so a call to any of it fails here as on the projector. The
   syntax side is the ES5 gate's (tools/legacy.mjs); legacy-polyfills.js
   and polyfills.js must put back the built-ins they promise. */
(function () {
    function drop(owner, name) {
        try {
            delete owner[name];
        } catch (error) {
            owner[name] = undefined;
        }
    }
    drop(Array, 'from');
    ['find', 'findIndex', 'fill'].forEach(function (name) {
        drop(Array.prototype, name);
    });
    drop(Object, 'assign');
    drop(NodeList.prototype, 'forEach');
    drop(KeyboardEvent.prototype, 'key');
    ['URLSearchParams', 'IntersectionObserver', 'Proxy'].forEach(function (name) {
        drop(window, name);
    });
    window.__legacyShim = true;
})();
