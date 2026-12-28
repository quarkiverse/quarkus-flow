import { LitElement, html, css } from 'lit';
import '@vaadin/button';
import '@vaadin/checkbox';
import '@vaadin/combo-box';
import '@vaadin/icon';
import '@vaadin/number-field';
import '@vaadin/text-area';
import '@vaadin/text-field';
import './qwc-flow-code-editor.js';

/**
 * The input of a new run: a form when the workflow declares an input schema, a JSON editor otherwise.
 * Fires flow-run-start with the input as text.
 */
export class QwcFlowRunForm extends LitElement {

    static styles = css`
        :host {
            display: flex;
            flex-direction: column;
            gap: 12px;
            min-height: 0;
        }

        .input {
            flex: 1 1 auto;
            display: flex;
            flex-direction: column;
        }

        .bar {
            display: flex;
            flex-wrap: wrap;
            align-items: center;
            gap: 8px 16px;
        }

        .bar h3 {
            flex: 1 1 auto;
            margin: 0;
        }

        .bar vaadin-button {
            margin: 0;
        }

        .editor {
            flex: 1 1 auto;
            min-height: 200px;
        }

        .fields {
            display: flex;
            flex-direction: column;
            align-items: stretch;
            gap: 8px;
            max-width: 500px;
        }

        .hint {
            color: var(--lumo-secondary-text-color);
            font-size: var(--lumo-font-size-s);
        }

        .error {
            color: var(--lumo-error-text-color);
            font-size: var(--lumo-font-size-s);
            overflow-wrap: anywhere;
        }
    `;

    static properties = {
        schema: { type: Object },
        // The input to start from, as text.
        input: { type: String },
        starting: { type: Boolean },
        _text: { state: true },
        _model: { state: true },
        _fieldErrors: { state: true },
    };

    constructor() {
        super();
        this.schema = null;
        this.input = '{}';
        this.starting = false;
        this._text = '{}';
        this._model = {};
        this._fieldErrors = {};
        // Capture, so the code editor does not also insert a line.
        this._runShortcut = { handleEvent: e => this._onKeyDown(e), capture: true };
    }

    willUpdate(changed) {
        if (changed.has('input') || changed.has('schema')) {
            this._text = this.input;
            this._model = this._initialModel();
            this._fieldErrors = {};
        }
    }

    render() {
        const problem = this._problem();
        return html`
            <div class="bar">
                <h3>New run</h3>
                <span class="hint">Shift + Enter to run</span>
                <vaadin-button id="execute-workflow"
                               theme="primary"
                               ?disabled=${this.starting || Boolean(problem)}
                               @click=${this._start}>
                    <vaadin-icon icon="font-awesome-solid:play" slot="prefix"></vaadin-icon>
                    ${this.starting ? 'Running…' : 'Run'}
                </vaadin-button>
            </div>
            <div class="input" @keydown=${this._runShortcut}>
                ${this._hasFields() ? this._renderFields() : this._renderEditor()}
            </div>
            <div role="status">
                ${problem ? html`<span class="error">${problem}</span>` : html`<span class="hint">${this._note()}</span>`}
            </div>
        `;
    }

    _renderEditor() {
        return html`
            <qwc-flow-code-editor
                    class="editor"
                    label="Workflow input"
                    .value=${this._text}
                    @value-changed=${e => this._text = e.detail.value}>
            </qwc-flow-code-editor>
        `;
    }

    _renderFields() {
        const required = this.schema.required ?? [];
        return html`
            <div class="fields">
                ${Object.entries(this.schema.properties).map(([name, field]) =>
                    this._renderField(name, field, required.includes(name)))}
            </div>
        `;
    }

    _renderField(name, field, required) {
        const value = this._model[name];
        if (Array.isArray(field.enum)) {
            return html`
                <vaadin-combo-box
                        label=${name}
                        ?required=${required}
                        .items=${field.enum}
                        .value=${value ?? ''}
                        @value-changed=${e => this._set(name, e.detail.value)}>
                </vaadin-combo-box>
            `;
        }
        switch (field.type) {
            case 'number':
            case 'integer':
                return html`
                    <vaadin-number-field
                            label=${name}
                            ?required=${required}
                            .value=${value ?? ''}
                            @value-changed=${e => this._set(name, e.detail.value === '' ? null : Number(e.detail.value))}>
                    </vaadin-number-field>
                `;
            case 'boolean':
                return html`
                    <vaadin-checkbox
                            label=${name}
                            .checked=${value === true}
                            @checked-changed=${e => this._set(name, e.detail.value)}>
                    </vaadin-checkbox>
                `;
            case 'array':
            case 'object':
                return html`
                    <vaadin-text-area
                            label="${name} (JSON)"
                            ?required=${required}
                            .value=${JSON.stringify(this._initialModel()[name], null, 2)}
                            .invalid=${Boolean(this._fieldErrors[name])}
                            .errorMessage=${this._fieldErrors[name] ?? ''}
                            @value-changed=${e => this._setJson(name, field.type, e.detail.value)}>
                    </vaadin-text-area>
                `;
            default:
                return html`
                    <vaadin-text-field
                            label=${name}
                            ?required=${required}
                            .value=${value ?? ''}
                            @value-changed=${e => this._set(name, e.detail.value)}>
                    </vaadin-text-field>
                `;
        }
    }

    _hasFields() {
        return Object.keys(this.schema?.properties ?? {}).length > 0;
    }

    // An agent's run records its internal scope, which has none of the fields the workflow asks for.
    _isForeign() {
        const names = Object.keys(this._parseObject(this.input) ?? {});
        return this._hasFields() && names.length > 0 && !names.some(name => name in this.schema.properties);
    }

    _initialModel() {
        return { ...this._defaultModel(), ...(this._isForeign() ? null : this._parseObject(this.input)) };
    }

    _defaultModel() {
        const defaults = { string: '', number: 0, integer: 0, boolean: false, array: [], object: {} };
        return Object.fromEntries(Object.entries(this.schema?.properties ?? {})
            .map(([name, field]) => [name, field.enum?.[0] ?? defaults[field.type ?? 'string'] ?? null]));
    }

    _set(name, value) {
        if (this._model[name] !== value) {
            this._model = { ...this._model, [name]: value };
        }
    }

    _setJson(name, type, text) {
        const { [name]: previous, ...errors } = this._fieldErrors;
        try {
            this._set(name, text.trim() ? JSON.parse(text) : (type === 'array' ? [] : {}));
        } catch (e) {
            errors[name] = `Not valid JSON: ${e.message}`;
        }
        this._fieldErrors = errors;
    }

    _parseObject(text) {
        try {
            const value = JSON.parse(text);
            return value && typeof value === 'object' && !Array.isArray(value) ? value : null;
        } catch {
            return null;
        }
    }

    _jsonError(text) {
        try {
            JSON.parse(text);
            return null;
        } catch (e) {
            return e.message;
        }
    }

    _problem() {
        if (this._hasFields()) {
            return Object.keys(this._fieldErrors).length > 0 ? 'Fix the fields with invalid JSON to run.' : null;
        }
        const text = this._text.trim();
        const error = /^[{[]/.test(text) ? this._jsonError(text) : null;
        return error && `Not valid JSON: ${error}`;
    }

    _note() {
        const text = this._text.trim();
        if (this._isForeign()) {
            return 'The fields of that run were not recorded. Fill them in to run again.';
        }
        if (this._hasFields()) {
            return '';
        }
        if (!text) {
            return 'Empty: the workflow receives {}.';
        }
        return this._jsonError(text) ? 'Not JSON: the workflow receives this as text.' : '';
    }

    _onKeyDown(e) {
        if (e.key === 'Enter' && e.shiftKey) {
            e.preventDefault();
            e.stopPropagation();
            this._start();
        }
    }

    _start() {
        if (this.starting || this._problem()) {
            return;
        }
        const input = this._hasFields() ? JSON.stringify(this._model, null, 2) : this._text.trim() || '{}';
        this.dispatchEvent(new CustomEvent('flow-run-start', { detail: { input } }));
    }
}

customElements.define('qwc-flow-run-form', QwcFlowRunForm);
