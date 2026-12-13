import { h } from '../core/dom';
import { KEY } from '../core/keys';
import { onActivate } from '../core/nav';
import type { Screen, ScreenStack } from '../core/screens';
import { icon } from './icons';

/**
 * The app's own keyboard for the remote, over the screen that asked for
 * it: digits, letters, the signs an address or a password takes, capitals
 * and a page of signs. The account's fields are typed here where the
 * system's keyboard cannot be trusted with a remote (the Android app:
 * projectors and boxes ship keyboards that close as they open). Arrows
 * move over the keys, OK types the focused one, Back closes it and keeps
 * the text. A keyboard plugged into the TV types too (onPhysicalKeys).
 */
export interface TextEntryOptions {
    readonly label: string;
    readonly value: string;
    readonly hint?: string;
    /** A password: dots until "Ver". */
    readonly secret?: boolean;
    /** Every change, as it is typed. */
    readonly onChange: (value: string) => void;
    /** "Listo", once the keyboard has closed. */
    readonly onDone: () => void;
}

type Page = 'lower' | 'upper' | 'signs';

const LETTERS: readonly string[] = ['1234567890-', 'abcdefghijk', 'lmnñopqrstu', 'vwxyz._@:/!'];
const SIGNS: readonly string[] = ['1234567890-', '.,:;/\\@#$%&', '*+=_!?\'"()~', '[]{}<>^|`'];
const COLUMNS = 11;

function rowsOf(page: Page): readonly string[] {
    if (page === 'signs') {
        return SIGNS;
    }
    return page === 'upper' ? LETTERS.map((row) => row.toUpperCase()) : LETTERS;
}

/**
 * Physical keys (a keyboard plugged into the TV, `adb shell input text`):
 * the characters typed, and Backspace, which the app otherwise reads as
 * Back. For screens whose fields take no DOM focus. Returns the way to
 * stop listening.
 */
export function onPhysicalKeys(type: (text: string) => void, erase: () => void): () => void {
    const press = (event: KeyboardEvent): void => {
        const code = event.charCode || event.which;
        if (code >= 32 && code !== 127 && !event.ctrlKey && !event.metaKey) {
            event.preventDefault();
            type(String.fromCharCode(code));
        }
    };
    const down = (event: KeyboardEvent): void => {
        if (event.keyCode === KEY.BACKSPACE) {
            event.preventDefault();
            event.stopPropagation();
            erase();
        }
    };
    // On the window, ahead of the app's own key handler (main.ts).
    window.addEventListener('keypress', press, true);
    window.addEventListener('keydown', down, true);
    return () => {
        window.removeEventListener('keypress', press, true);
        window.removeEventListener('keydown', down, true);
    };
}

export function textEntry(stack: ScreenStack, options: TextEntryOptions): Screen {
    let value = options.value;
    let page: Page = 'lower';
    let shown = !options.secret;
    let stopKeys: (() => void) | null = null;

    const text = h('span', 'entry__text');
    const box = h('div', 'entry__value', text, h('span', 'entry__caret'));
    const keys: HTMLElement[] = [];
    const caps = h('div', { className: 'key key--ctl', text: 'Mayús' });
    const signs = h('div', 'key key--ctl');
    const reveal = h('div', 'key key--ctl');

    const draw = (): void => {
        text.textContent = shown ? value : value.replace(/[\s\S]/g, '•');
        // A long address: its end, where the typing is, stays in view.
        box.scrollLeft = box.scrollWidth;
    };
    const set = (next: string): void => {
        value = next;
        draw();
        options.onChange(value);
    };
    const type = (char: string): void => set(value + char);
    const erase = (): void => set(value.slice(0, -1));

    const layout = (): void => {
        const rows = rowsOf(page);
        keys.forEach((key, index) => {
            const char = rows[Math.floor(index / COLUMNS)].charAt(index % COLUMNS);
            key.textContent = char;
            key.style.display = char ? '' : 'none';
        });
        caps.classList.toggle('is-on', page === 'upper');
        signs.textContent = page === 'signs' ? 'abc' : '#+=';
        reveal.textContent = shown ? 'Ocultar' : 'Ver';
    };

    const board = h('div', 'entry__keys');
    for (let row = 0; row < LETTERS.length; row++) {
        const line = h('div', 'keyboard__row');
        for (let column = 0; column < COLUMNS; column++) {
            const key = onActivate(h('div', 'key'), () => type(key.textContent ?? ''));
            keys.push(key);
            line.appendChild(key);
        }
        board.appendChild(line);
    }
    onActivate(caps, () => {
        page = page === 'upper' ? 'lower' : 'upper';
        layout();
    });
    onActivate(signs, () => {
        page = page === 'signs' ? 'lower' : 'signs';
        layout();
    });
    onActivate(reveal, () => {
        shown = !shown;
        layout();
        draw();
    });
    const done = onActivate(
        h('div', { className: `key key--ctl key--done${options.secret ? '' : ' key--done-wide'}`, text: 'Listo' }),
        () => {
            stack.pop();
            options.onDone();
        }
    );
    board.appendChild(
        h(
            'div',
            'keyboard__row',
            caps,
            signs,
            onActivate(h('div', 'key key--ctl', icon('space')), () => type(' ')),
            onActivate(h('div', 'key key--ctl', icon('backspace')), erase),
            onActivate(h('div', { className: 'key key--ctl', text: 'Vaciar' }), () => set('')),
            options.secret ? reveal : null,
            done
        )
    );

    const el = h(
        'div',
        'dialog entry',
        h(
            'div',
            'entry__panel',
            h('div', { className: 'entry__label', text: options.label }),
            box,
            h('div', { className: 'entry__hint', text: options.hint ?? '' }),
            board,
            h('div', {
                className: 'entry__help',
                text: 'OK escribe la tecla · «Listo» pasa al siguiente · Atrás cierra el teclado',
            })
        )
    );
    layout();
    draw();

    return {
        el,
        overlay: true,
        // The first letter: the digits' row is one Up away.
        initialFocus: () => keys[COLUMNS],
        onShow: () => {
            stopKeys = stopKeys ?? onPhysicalKeys(type, erase);
            draw();
        },
        onHide: () => {
            stopKeys?.();
            stopKeys = null;
        },
    };
}
