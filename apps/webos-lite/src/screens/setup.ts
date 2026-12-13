import { h } from '../core/dom';
import { requestErrorText } from '../core/http';
import type { Action } from '../core/keys';
import { isEditable, moveWithin, nav, onActivate, onFocus, registerGroup } from '../core/nav';
import { redact } from '../core/redact';
import type { Screen } from '../core/screens';
import { onPhysicalKeys, type TextEntryOptions } from '../ui/text-entry';
import { accountProblem, accountSummary } from '../xtream/account';
import { XtreamClient, type XtreamCredentials } from '../xtream/client';
import { normalizeServerInput } from '../xtream/server-url';

/**
 * First run (and "Editar cuenta"): the provider's server, user and
 * password, typed with the TV's on-screen keyboard, or with the app's own
 * where the options bring one (`keyboard`). "Probar y guardar" asks
 * `player_api.php` for the account before keeping anything; the password
 * is never shown back, and errors never quote it.
 */
export interface SetupOptions {
    readonly initial: XtreamCredentials | null;
    readonly onSaved: (credentials: XtreamCredentials) => void;
    readonly save: (credentials: XtreamCredentials) => boolean;
    /** Told what is about to be tested, so a failed test need not be typed again. */
    readonly attempt?: (credentials: XtreamCredentials) => void;
    /**
     * Opens the app's own keyboard (ui/text-entry.ts). With it the fields
     * never take the DOM focus, so the system's keyboard stays out: OK on
     * a field opens this one, and a keyboard plugged into the TV types
     * straight into the focused field.
     */
    readonly keyboard?: (entry: TextEntryOptions) => void;
}

const LEAD = 'Los datos de tu proveedor Xtream. Quedan guardados solo en esta tele.';
const SERVER_HINT = 'Con el puerto, si tiene: http://servidor.com:8080';

function field(label: string, input: HTMLInputElement, hint: string): HTMLElement {
    return h(
        'label',
        'setup__field',
        h('span', { className: 'setup__label', text: label }),
        input,
        h('span', { className: 'setup__hint', text: hint })
    );
}

function textInput(type: string, value: string, placeholder: string): HTMLInputElement {
    const input = h('input', {
        className: 'setup__input f',
        attrs: {
            type,
            autocomplete: 'off',
            autocapitalize: 'off',
            autocorrect: 'off',
            spellcheck: 'false',
            placeholder,
        },
    });
    input.value = value;
    return input;
}

export class SetupScreen implements Screen {
    readonly el: HTMLElement;
    private readonly server: HTMLInputElement;
    private readonly user: HTMLInputElement;
    private readonly pass: HTMLInputElement;
    private readonly status: HTMLElement;
    private readonly submit: HTMLElement;
    private busy = false;
    /** The field last typed into with physical keys: OK on it moves on. */
    private keyed: HTMLInputElement | null = null;
    private stopKeys: (() => void) | null = null;

    constructor(private readonly options: SetupOptions) {
        const initial = options.initial;
        this.server = textInput('text', initial?.server ?? '', 'http://servidor.com:8080');
        this.user = textInput('text', initial?.username ?? '', 'usuario');
        this.pass = textInput('password', initial?.password ?? '', 'contraseña');
        this.status = h('div', 'setup__status');
        this.submit = onActivate(
            h('div', { className: 'button button--primary setup__submit', text: 'Probar y guardar' }),
            () => void this.trySave()
        );
        const reveal = onActivate(
            h('div', { className: 'button button--small', text: 'Mostrar contraseña' }),
            () => {
                const shown = this.pass.type === 'text';
                this.pass.type = shown ? 'password' : 'text';
                reveal.textContent = shown ? 'Mostrar contraseña' : 'Ocultar contraseña';
            }
        );
        const actions = h('div', 'setup__actions', this.submit, reveal);
        // Down from the fields lands on "Probar y guardar", not on the
        // nearer "Mostrar contraseña".
        registerGroup({
            el: actions,
            enter: () => this.submit,
            move: (direction, from) => {
                if (direction === 'up' || direction === 'down') {
                    return null;
                }
                const next = moveWithin(actions, direction, from);
                if (next) {
                    nav.focus(next);
                }
                return !!next;
            },
        });
        this.el = h(
            'div',
            'screen setup room',
            h(
                'div',
                'setup__panel',
                h('div', { className: 'brand setup__logo', text: 'TiagoTV' }),
                h('h1', { className: 'setup__title', text: 'Conectá tu cuenta' }),
                h('p', {
                    className: 'setup__lead',
                    text: options.keyboard ? `${LEAD} Pulsá OK sobre un campo para escribir.` : LEAD,
                }),
                field('Servidor', this.server, SERVER_HINT),
                field('Usuario', this.user, ''),
                field('Contraseña', this.pass, ''),
                actions,
                this.status
            )
        );
        if (options.keyboard) {
            this.ownKeyboard(options.keyboard);
        }
    }

    /** The fields as plain focusables: OK opens the app's keyboard. */
    private ownKeyboard(open: (entry: TextEntryOptions) => void): void {
        const fields: readonly [HTMLInputElement, string, string][] = [
            [this.server, 'Servidor', SERVER_HINT],
            [this.user, 'Usuario', ''],
            [this.pass, 'Contraseña', ''],
        ];
        for (const [input, label, hint] of fields) {
            input.readOnly = true;
            onFocus(input, () => {
                this.keyed = null;
            });
            onActivate(input, () => {
                if (this.keyed === input) {
                    this.advance(input);
                    return;
                }
                open({
                    label,
                    hint,
                    value: input.value,
                    secret: input.type === 'password',
                    onChange: (value) => {
                        input.value = value;
                    },
                    onDone: () => this.advance(input),
                });
            });
        }
    }

    /** The account's field the remote is on, if any. */
    private focusedField(): HTMLInputElement | null {
        const focused = nav.focused;
        return focused === this.server || focused === this.user || focused === this.pass
            ? (focused as HTMLInputElement)
            : null;
    }

    /** The next field, or "Probar y guardar" after the last one. */
    private advance(input: HTMLInputElement): void {
        const order = [this.server, this.user, this.pass];
        const next = order[order.indexOf(input) + 1];
        nav.focus(next ?? this.submit);
        if (!next) {
            void this.trySave();
        }
    }

    onShow(): void {
        if (!this.options.keyboard || this.stopKeys) {
            return;
        }
        this.stopKeys = onPhysicalKeys(
            (text) => {
                const input = this.focusedField();
                if (input) {
                    input.value += text;
                    this.keyed = input;
                }
            },
            () => {
                const input = this.focusedField();
                if (input) {
                    input.value = input.value.slice(0, -1);
                    this.keyed = input;
                }
            }
        );
    }

    onHide(): void {
        this.stopKeys?.();
        this.stopKeys = null;
    }

    initialFocus(): HTMLElement {
        return this.options.initial ? this.submit : this.server;
    }

    onKey(action: Action): boolean {
        const focused = nav.focused;
        // With the app's keyboard, OK activates the field (ownKeyboard).
        if (action !== 'ok' || !isEditable(focused)) {
            return false;
        }
        if (!focused.value) {
            // Opens the on-screen keyboard again.
            focused.blur();
            focused.focus();
            return true;
        }
        this.advance(focused);
        return true;
    }

    onBack(): boolean {
        const focused = nav.focused;
        if (isEditable(focused) && document.activeElement === focused) {
            focused.blur();
            return true;
        }
        // On the first run Back reaches the root: the app asks to exit.
        return false;
    }

    private say(text: string, tone: 'info' | 'error' | 'ok'): void {
        this.status.className = `setup__status is-${tone}`;
        this.status.textContent = text;
    }

    private async trySave(): Promise<void> {
        if (this.busy) {
            return;
        }
        let server: string;
        try {
            server = normalizeServerInput(this.server.value);
        } catch (error) {
            this.say((error as Error).message, 'error');
            nav.focus(this.server);
            return;
        }
        const credentials: XtreamCredentials = {
            server,
            username: this.user.value.trim(),
            password: this.pass.value,
        };
        if (!credentials.username || !credentials.password) {
            this.say('Faltan el usuario o la contraseña.', 'error');
            nav.focus(credentials.username ? this.pass : this.user);
            return;
        }
        this.busy = true;
        this.options.attempt?.(credentials);
        this.say('Probando la cuenta…', 'info');
        const client = new XtreamClient(credentials);
        try {
            const account = await client.account();
            const problem = accountProblem(account);
            if (problem) {
                this.say(problem, 'error');
                return;
            }
            if (!this.options.save(credentials)) {
                this.say('La tele no dejó guardar los datos (almacenamiento lleno).', 'error');
                return;
            }
            this.say(`Cuenta lista: ${accountSummary(account)}`, 'ok');
            setTimeout(() => this.options.onSaved(credentials), 1200);
        } catch (error) {
            this.say(redact(requestErrorText(error), client.secrets), 'error');
        } finally {
            this.busy = false;
        }
    }
}
