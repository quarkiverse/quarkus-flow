import { LitElement, html, css } from 'lit';
import { observeState } from 'lit-element-state';
import { themeState } from 'theme-state';
import { closeBrackets, closeBracketsKeymap, insertBracket } from '@codemirror/autocomplete';
import { defaultKeymap, history, historyKeymap, indentWithTab } from '@codemirror/commands';
import { json } from '@codemirror/lang-json';
import { bracketMatching, foldGutter, foldKeymap } from '@codemirror/language';
import { Compartment, EditorState } from '@codemirror/state';
import { EditorView, highlightActiveLineGutter, keymap, lineNumbers } from '@codemirror/view';
import { basicDark } from '@qomponent/qui-code-block/darkTheme.js';
import { basicLight } from '@qomponent/qui-code-block/lightTheme.js';

/**
 * A code editor that fills its container and scrolls inside, built from the CodeMirror modules the Dev UI ships.
 * Unlike the Dev UI's own code block, it closes brackets and quotes and folds objects and arrays.
 * Fires value-changed as the text changes.
 */
export class QwcFlowCodeEditor extends observeState(LitElement) {

    static styles = css`
        :host {
            display: block;
            position: relative;
            min-height: 0;
        }

        /* Out of the flow, so a long text scrolls inside instead of stretching the container. */
        #editor {
            position: absolute;
            inset: 0;
        }

        .cm-editor {
            height: 100%;
        }

        .cm-editor.cm-focused {
            outline: 1px solid var(--lumo-primary-color-50pct);
            outline-offset: -1px;
        }

        .cm-scroller {
            overflow: auto;
        }
    `;

    static properties = {
        value: { type: String },
        // 'json' or 'text'
        mode: { type: String },
        readonly: { type: Boolean },
        label: { type: String },
    };

    constructor() {
        super();
        this.value = '';
        this.mode = 'json';
        this.readonly = false;
        this.label = '';
        this._theme = new Compartment();
        this._language = new Compartment();
    }

    render() {
        // Read here, so a theme change renders again.
        this._themeName = themeState.theme.name;
        return html`<div id="editor"></div>`;
    }

    connectedCallback() {
        super.connectedCallback();
        if (this.hasUpdated) {
            this._createView();
        }
    }

    disconnectedCallback() {
        this._view?.destroy();
        this._view = null;
        super.disconnectedCallback();
    }

    firstUpdated() {
        this._createView();
    }

    updated(changed) {
        if (!this._view) {
            return;
        }
        const effects = [this._theme.reconfigure(this._themeExtension())];
        if (changed.has('mode')) {
            effects.push(this._language.reconfigure(this._languageExtension()));
        }
        const current = this._view.state.doc.toString();
        const changes = current === this.value ? undefined : { from: 0, to: current.length, insert: this.value };
        this._view.dispatch({ changes, effects });
    }

    _createView() {
        this._view = new EditorView({
            parent: this.renderRoot.querySelector('#editor'),
            root: this.renderRoot,
            state: EditorState.create({ doc: this.value, extensions: this._extensions() }),
        });
        this._closeComposedQuotes(this._view);
    }

    _extensions() {
        return [
            this._theme.of(this._themeExtension()),
            this._language.of(this._languageExtension()),
            lineNumbers(),
            foldGutter(),
            bracketMatching(),
            EditorView.lineWrapping,
            EditorView.contentAttributes.of({ 'aria-label': this.label }),
            this.readonly ? EditorState.readOnly.of(true) : this._editing(),
            keymap.of([...foldKeymap, ...defaultKeymap]),
        ];
    }

    _editing() {
        return [
            history(),
            closeBrackets(),
            highlightActiveLineGutter(),
            keymap.of([...closeBracketsKeymap, ...historyKeymap, indentWithTab]),
            EditorView.updateListener.of(update => {
                update.transactions.filter(it => it.isUserEvent('input.type.compose'))
                    .forEach(it => it.changes.iterChanges((fromA, toA, fromB, toB, text) => this._composed = text.toString()));
                if (update.docChanged) {
                    this.value = update.state.doc.toString();
                    this.dispatchEvent(new CustomEvent('value-changed', { detail: { value: this.value } }));
                }
            }),
        ];
    }

    // On layouts where the quote is a dead key it ends a composition, which closeBrackets() ignores.
    _closeComposedQuotes(view) {
        // Chrome composes in an EditContext, which does not fire composition events on the element.
        const source = view.contentDOM.editContext ?? view.contentDOM;
        source.addEventListener('compositionend', () => {
            const composed = this._composed;
            this._composed = null;
            // The quote alone, or with the letter that followed it when the two don't combine.
            if (composed?.startsWith('"') && composed.length <= 2) {
                setTimeout(() => this._retypeQuote(view, composed));
            }
        });
    }

    _retypeQuote(view, composed) {
        const { empty, head } = view.state.selection.main;
        const from = head - composed.length;
        if (view !== this._view || !empty || view.state.sliceDoc(from, head) !== composed) {
            return;
        }
        const erased = view.state.update({ changes: { from, to: head } });
        const quoted = insertBracket(erased.state, '"');
        if (quoted) {
            view.dispatch(erased);
            view.dispatch(quoted);
            view.dispatch(view.state.replaceSelection(composed.slice(1)));
        }
    }

    _themeExtension() {
        return this._themeName === 'light' ? basicLight : basicDark;
    }

    _languageExtension() {
        return this.mode === 'json' ? json() : [];
    }
}

customElements.define('qwc-flow-code-editor', QwcFlowCodeEditor);
