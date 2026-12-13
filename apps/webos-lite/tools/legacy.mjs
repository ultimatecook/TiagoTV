/**
 * The "legacy" page for Android devices whose system WebView is older than
 * Chrome 53 and cannot be updated (Android 6 sets without Google Play,
 * such as the ViewSonic M2e projector: Chromium 48). The Android shell
 * loads index-legacy.html there (WebEngine.kt); every other target keeps
 * the Chrome 53 build.
 *
 *   - script: the Chrome 53 bundle, lowered to ES5 by Babel (Chrome 48
 *     lacks destructuring and default parameters, and runs let/const and
 *     classes only in strict mode; esbuild cannot lower any of them);
 *   - polyfills: legacy-polyfills.js before the usual banner, for the few
 *     built-ins Chrome 44–52 still lack;
 *   - stylesheet: CSS custom properties (Chrome 49) replaced by their
 *     `:root` values, which never change at run time.
 */
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import vm from 'node:vm';
import * as esbuild from 'esbuild';
import { checkApis, checkCss, checkSyntax } from './gates.mjs';
import { requireHoisted } from './resolve-hoisted.mjs';

export const LEGACY_FILES = {
    html: 'index-legacy.html',
    script: 'app-legacy.js',
    styles: 'app-legacy.css',
};

/** Built-ins legacy-polyfills.js adds (Chrome 45 shipped them; Android 6's emulator has 44). */
export const LEGACY_POLYFILLED = [
    'Array.from',
    'Array.prototype.find',
    'Array.prototype.findIndex',
    'Array.prototype.fill',
];

export function readLegacyPolyfills(src) {
    return readFileSync(join(src, 'legacy-polyfills.js'), 'utf8').trim();
}

/** The Chrome 53 bundle (unminified, polyfills excluded) as minified ES5. */
export async function lowerScript(code, { dev = false } = {}) {
    const babel = requireHoisted('@babel/core');
    const presetEnv = requireHoisted('@babel/preset-env');
    const lowered = babel.transformSync(code, {
        babelrc: false,
        configFile: false,
        sourceType: 'script',
        compact: false,
        presets: [[presetEnv, { modules: false, forceAllTransforms: true }]],
    });
    const result = await esbuild.transform(lowered.code, {
        target: 'es5',
        minify: !dev,
        legalComments: 'none',
    });
    return result.code;
}

const ROOT_BLOCK = /:root\s*\{([^}]*)\}/g;
const DECLARATION = /(^|[;{\s])(--[\w-]+)\s*:/g;

/**
 * Replaces each `var(--name)` with the value `:root` gives it. Throws on a
 * custom property declared anywhere else (a value that could change with
 * the selector or at run time cannot be inlined) or never declared.
 */
export function flattenCustomProperties(source) {
    const css = source.replace(/\/\*[\s\S]*?\*\//g, '');
    const values = new Map();
    const rest = css.replace(ROOT_BLOCK, (block, body) => {
        let kept = '';
        for (const part of body.split(';')) {
            const match = /^\s*(--[\w-]+)\s*:\s*([\s\S]*?)\s*$/.exec(part);
            if (match) {
                values.set(match[1], match[2]);
            } else if (part.trim()) {
                kept += `${part.trim()};`;
            }
        }
        return kept ? `:root{${kept}}` : '';
    });
    const stray = DECLARATION.exec(rest);
    DECLARATION.lastIndex = 0;
    if (stray) {
        throw new Error(
            `custom property ${stray[2]} is declared outside :root`
        );
    }
    const resolve = (text, depth) =>
        text.replace(
            /var\(\s*(--[\w-]+)\s*(?:,([^()]*))?\)/g,
            (whole, name, fallback) => {
                if (depth > 8) {
                    throw new Error(`custom property ${name} refers to itself`);
                }
                const value = values.has(name)
                    ? values.get(name)
                    : fallback?.trim();
                if (value === undefined) {
                    throw new Error(
                        `custom property ${name} is never declared`
                    );
                }
                return resolve(value, depth + 1);
            }
        );
    return resolve(rest, 0);
}

/** index.html, pointed at the legacy script and stylesheet. */
export function legacyHtml(html) {
    const out = html
        .replace('href="app.css"', `href="${LEGACY_FILES.styles}"`)
        .replace('src="app.js"', `src="${LEGACY_FILES.script}"`);
    if (
        !out.includes(LEGACY_FILES.styles) ||
        !out.includes(LEGACY_FILES.script)
    ) {
        throw new Error('index.html no longer links app.css and app.js');
    }
    return out;
}

/** Built-ins Chrome 48 lacks that the ES5 syntax gate cannot see. */
const LEGACY_APIS = [
    [/\bURLSearchParams\b|\.searchParams\b/, 'URLSearchParams (Chrome 49)'],
    [/\bIntersectionObserver\b/, 'IntersectionObserver (Chrome 51)'],
    [/\bnew Proxy\b/, 'Proxy (Chrome 49)'],
    [
        /\bRegExp\(\s*("[^"]*"|'[^']*')\s*,\s*["'][gim]*[suy]/,
        'RegExp s/u/y flags (Chrome 49–62)',
    ],
];

/** Runs the legacy banner in a realm without what it promises, as gates.mjs does for polyfills.js. */
export function checkLegacyPolyfills(code, file) {
    const context = vm.createContext({});
    vm.runInContext(
        LEGACY_POLYFILLED.map((name) => `delete ${name};`).join('\n'),
        context
    );
    try {
        vm.runInContext(code, context);
    } catch (error) {
        return [
            { file, line: 1, message: `polyfills throw: ${error.message}` },
        ];
    }
    const checks = [
        ["Array.from('ab').join('')", 'ab'],
        [
            "Array.from({ length: 2, 0: 'x', 1: 'y' }, function (v, i) { return v + i; }).join('')",
            'x0y1',
        ],
        ['[4, 5, 6].find(function (v) { return v > 4; })', 5],
        ['[4, 5, 6].findIndex(function (v) { return v > 9; })', -1],
        ['[0, 0, 0].fill(7, 1).join()', '0,7,7'],
    ];
    return checks
        .filter(([expression, expected]) => {
            try {
                return vm.runInContext(expression, context) !== expected;
            } catch {
                return true;
            }
        })
        .map(([expression]) => ({
            file,
            line: 1,
            message: `polyfill wrong: ${expression}`,
        }));
}

/** The legacy page's gates: ES5 only, no Chrome 49+ built-in, no custom property left. */
export function checkLegacyBuild(dir, banner, legacyPolyfills) {
    const read = (name) => readFileSync(join(dir, name), 'utf8');
    const script = read(LEGACY_FILES.script);
    const styles = read(LEGACY_FILES.styles);
    const file = LEGACY_FILES.script;
    const problems = [
        ...checkSyntax(script, file, 5),
        ...checkApis(script, file),
        ...checkLegacyPolyfills(legacyPolyfills, 'legacy-polyfills.js'),
        ...checkCss(styles, LEGACY_FILES.styles),
    ];
    if (!script.startsWith(banner)) {
        problems.push({ file, line: 1, message: 'polyfills are not first' });
    }
    for (const [pattern, name] of LEGACY_APIS) {
        if (pattern.test(script)) {
            problems.push({ file, line: 0, message: `uses ${name}` });
        }
    }
    if (/var\(\s*--/.test(styles)) {
        problems.push({
            file: LEGACY_FILES.styles,
            line: 0,
            message: 'CSS custom property left (Chrome 49)',
        });
    }
    return problems;
}
