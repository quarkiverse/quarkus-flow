import { QwcHotReloadElement, html, css } from 'qwc-hot-reload-element';
import { JsonRpc } from 'jsonrpc';
import { instanceStorageEnabled } from 'build-time-data';
import '@vaadin/button';
import '@vaadin/icon';
import '@vaadin/progress-bar';
import '@vaadin/tabs';
import { InstanceUpdates } from './qwc-flow-instance-updates.js';
import { elapsed, formatDateTime, formatDuration, formatTime, statusBadge } from './qwc-flow-instance-format.js';
import './openworkflowspec-diagram-editor.js';
import './qwc-flow-code-editor.js';
import './qwc-flow-instance-waterfall.js';
import './qwc-flow-run-form.js';
import './qwc-flow-workflow-header.js';

const VIEWS = ['runs', 'diagram'];

// What was typed for the runs started here, by instance id. An agent's run records its internal scope as the input.
const typedInputs = new Map();

/**
 * Everything about one workflow: its runs, the timeline of the selected one, a form to start another, and its diagram.
 * Fires flow-workflow-back, and flow-run-selected with the id of the run on screen.
 */
export class QwcFlowWorkflowPage extends QwcHotReloadElement {

    static styles = css`
        :host {
            display: flex;
            flex-direction: column;
            height: 100%;
            min-height: 0;
            container-type: inline-size;
        }

        qwc-flow-workflow-header {
            flex: none;
        }

        /* The diagram needs a height even when no ancestor has a definite one. */
        .diagram {
            flex: 1 1 auto;
            position: relative;
            min-height: 520px;
            overflow: hidden;
        }

        .body {
            flex: 1 1 auto;
            display: flex;
            min-height: 0;
        }

        aside {
            flex: 0 0 236px;
            display: flex;
            flex-direction: column;
            gap: 4px;
            padding: 8px;
            box-sizing: border-box;
            min-height: 0;
            border-right: 1px solid var(--lumo-contrast-10pct);
        }

        aside > vaadin-button {
            margin: 0;
        }

        aside vaadin-tabs {
            flex: none;
            white-space: nowrap;
        }

        .runs {
            flex: 1 1 auto;
            min-height: 0;
            margin: 0;
            padding: 2px;
            overflow: auto;
            list-style: none;
        }

        .runs li {
            position: relative;
        }

        /* Over the free end of the second line of the selected run: a button can't contain another. */
        .again {
            position: absolute;
            right: 4px;
            bottom: 4px;
            margin: 0;
            padding: 0 4px;
        }

        .again vaadin-icon {
            width: 14px;
            height: 14px;
        }

        .run {
            display: grid;
            grid-template-columns: 1fr auto;
            align-items: center;
            gap: 2px 8px;
            width: 100%;
            padding: 8px;
            border: none;
            border-radius: var(--lumo-border-radius-m);
            background: none;
            color: var(--lumo-body-text-color);
            font: inherit;
            font-size: var(--lumo-font-size-s);
            font-variant-numeric: tabular-nums;
            text-align: left;
            cursor: pointer;
        }

        .run:hover {
            background: var(--lumo-contrast-5pct);
        }

        .run[aria-current='true'] {
            background: var(--lumo-primary-color-10pct);
        }

        .run:focus-visible {
            outline: 2px solid var(--lumo-primary-color);
            outline-offset: -1px;
        }

        .run .badge {
            justify-self: start;
        }

        .started, .secondary {
            color: var(--lumo-secondary-text-color);
            font-size: var(--lumo-font-size-s);
        }

        .empty {
            padding: 8px;
        }

        main {
            flex: 1 1 0;
            min-width: 0;
            min-height: 0;
        }

        .compose {
            display: flex;
            flex-direction: column;
            gap: 16px;
            box-sizing: border-box;
            height: 100%;
            padding: 8px 16px;
            overflow: auto;
        }

        .compose p {
            margin: 0;
        }

        qwc-flow-run-form, .result {
            flex: 1 0 auto;
        }

        .result {
            display: flex;
            flex-direction: column;
            gap: 8px;
        }

        .result qwc-flow-code-editor {
            flex: 1 1 auto;
            min-height: 200px;
        }

        .result h3 {
            margin: 0;
        }

        @container (max-width: 1000px) {
            .body {
                flex-direction: column;
            }

            aside {
                flex: none;
                flex-direction: row;
                align-items: center;
                border-right: none;
                border-bottom: 1px solid var(--lumo-contrast-10pct);
            }

            .runs {
                display: flex;
                gap: 4px;
            }

            .run {
                width: 220px;
            }
        }
    `;

    static properties = {
        // WorkflowInfo from backend: { id, description }
        workflow: { type: Object },
        extensionName: { type: String },
        view: { type: String },
        // The run to open first; the latest one when absent.
        instanceId: { type: String },
        composing: { type: Boolean },
        _instances: { state: true },
        _instance: { state: true },
        _taskRuns: { state: true },
        _onlyFailed: { state: true },
        _schema: { state: true },
        _input: { state: true },
        _starting: { state: true },
        _result: { state: true },
    };

    constructor() {
        super();
        this.view = 'runs';
        this.instanceId = null;
        this.composing = false;
        this._instances = null;
        this._instance = null;
        this._taskRuns = [];
        this._onlyFailed = false;
        this._schema = null;
        this._input = '{}';
        this._starting = false;
        this._result = null;
        this._started = null;
        this._foreignIds = new Set();
        if (instanceStorageEnabled) {
            this._updates = new InstanceUpdates(this, () => this.jsonRpc);
        }
    }

    connectedCallback() {
        this.jsonRpc = new JsonRpc(this.extensionName);
        super.connectedCallback();
        this._loadSchema();
    }

    hotReload() {
        // A live reload drops the subscription and any answer in flight, and empties the store.
        this._starting = false;
        this._started = null;
        this._loadSchema();
        this._updates?.restart();
    }

    render() {
        return html`
            <qwc-flow-workflow-header
                    .workflowId=${this.workflow.id}
                    .description=${this.workflow.description ?? ''}
                    @flow-header-back=${() => this.dispatchEvent(new CustomEvent('flow-workflow-back'))}>
                <vaadin-tabs .selected=${VIEWS.indexOf(this.view)}
                             @selected-changed=${e => this.view = VIEWS[e.detail.value]}>
                    <vaadin-tab>Runs</vaadin-tab>
                    <vaadin-tab>Diagram</vaadin-tab>
                </vaadin-tabs>
            </qwc-flow-workflow-header>
            ${this.view === 'diagram' ? this._renderDiagram() : this._renderRuns()}
        `;
    }

    _renderDiagram() {
        const { namespace, name, version } = this.workflow.id;
        return html`
            <div class="diagram">
                <qwc-openworkflowspec-diagram-editor
                        .workflow=${this.workflow}
                        .readonly=${true}
                        .workflowKey="show-${namespace}-${name}-${version}">
                </qwc-openworkflowspec-diagram-editor>
            </div>
        `;
    }

    _renderRuns() {
        return html`
            <div class="body">
                ${instanceStorageEnabled ? this._renderList() : ''}
                <main>${this._renderMain()}</main>
            </div>
        `;
    }

    _renderList() {
        const instances = this._instances ?? [];
        const failed = instances.filter(it => it.status === 'FAULTED');
        const shown = this._onlyFailed ? failed : instances;
        return html`
            <aside aria-label="Runs of ${this.workflow.id.name}">
                <vaadin-button theme="primary" ?disabled=${this._isComposing()} @click=${() => this._compose('{}')}>
                    <vaadin-icon icon="font-awesome-solid:plus" slot="prefix"></vaadin-icon>
                    New run
                </vaadin-button>
                <vaadin-tabs theme="small equal-width-tabs"
                             .selected=${this._onlyFailed ? 1 : 0}
                             @selected-changed=${e => this._onlyFailed = e.detail.value === 1}>
                    <vaadin-tab>All ${instances.length}</vaadin-tab>
                    <vaadin-tab>Failed ${failed.length}</vaadin-tab>
                </vaadin-tabs>
                ${this._instances && shown.length === 0
                    ? html`<span class="secondary empty">${this._onlyFailed ? 'No failed runs.' : 'No runs yet.'}</span>`
                    : html`
                        <ul class="runs" @keydown=${this._moveFocus}>
                            ${shown.map(instance => this._renderRun(instance))}
                        </ul>
                    `}
            </aside>
        `;
    }

    _renderRun(instance) {
        const current = !this._isComposing() && instance.instanceId === this.instanceId;
        return html`
            <li>
                <button class="run"
                        data-id=${instance.instanceId}
                        aria-current=${current}
                        title="${instance.instanceId}&#10;Started ${formatDateTime(instance.startTime)}"
                        @click=${() => this._open(instance.instanceId)}>
                    <span class="badge">${statusBadge(instance.status)}</span>
                    <span>${formatDuration(elapsed(instance, this._updates.now))}</span>
                    <span class="started">${formatTime(instance.startTime)}</span>
                </button>
                ${current ? html`
                    <vaadin-button class="again"
                                   theme="tertiary small"
                                   title="Start a new run from the input of this one"
                                   ?disabled=${this._instance?.instanceId !== instance.instanceId}
                                   @click=${this._runAgain}>
                        <vaadin-icon icon="font-awesome-solid:rotate-right" slot="prefix"></vaadin-icon>
                        Run again
                    </vaadin-button>
                ` : ''}
            </li>
        `;
    }

    _renderMain() {
        if (this._isComposing()) {
            return this._renderCompose();
        }
        if (!this._instance) {
            return html`<vaadin-progress-bar indeterminate aria-label="Loading the run"></vaadin-progress-bar>`;
        }
        return html`
            <qwc-flow-instance-waterfall
                    .instance=${this._instance}
                    .taskRuns=${this._taskRuns}
                    .now=${this._updates.now}>
            </qwc-flow-instance-waterfall>
        `;
    }

    _renderCompose() {
        return html`
            <div class="compose">
                <qwc-flow-run-form
                        .schema=${this._schema}
                        .input=${this._input}
                        .starting=${this._starting}
                        @flow-run-start=${e => this._start(e.detail.input)}>
                </qwc-flow-run-form>
                ${this._renderResult()}
                ${instanceStorageEnabled ? '' : html`
                    <p class="secondary">
                        Runs are not recorded. Remove
                        <code>quarkus.flow.devui.backend.storage.enabled=false</code> and restart to list them here
                        with the timeline of their tasks.
                    </p>
                `}
            </div>
        `;
    }

    _renderResult() {
        if (!this._result) {
            return '';
        }
        const { error, data } = this._result;
        return html`
            <div class="result" role="status">
                <h3>${error ? 'Error' : 'Output'}</h3>
                <qwc-flow-code-editor
                        readonly
                        label=${error ? 'Error' : 'Output'}
                        mode=${error || typeof data === 'string' ? 'text' : 'json'}
                        .value=${error ?? (typeof data === 'string' ? data : JSON.stringify(data ?? null, null, 2))}>
                </qwc-flow-code-editor>
            </div>
        `;
    }

    _isComposing() {
        return !instanceStorageEnabled || this.composing || this._instances?.length === 0;
    }

    // ---------- Runs ----------

    hasRunning() {
        return Boolean(this._instances?.some(it => !it.endTime));
    }

    isRelevant(instanceId) {
        return !this._foreignIds.has(instanceId);
    }

    async loadInstances(isCurrent, changedIds) {
        const { result: instances } = await this.jsonRpc.listWorkflowInstances({ id: this.workflow.id });
        if (!isCurrent()) {
            return;
        }
        const ids = new Set(instances.map(it => it.instanceId));
        changedIds.forEach(id => ids.has(id) || this._foreignIds.add(id));
        this._instances = instances;
        this._followStarted(instances);
        if (!ids.has(this.instanceId)) {
            this._select(instances[0]?.instanceId ?? null);
        }
        await this._loadInstance(isCurrent);
    }

    _followStarted(instances) {
        if (!this._started) {
            return;
        }
        // A bean that starts the workflow doesn't tell the instance id: follow the first run that was not there before.
        const { instanceId, knownIds } = this._started;
        const started = instances.findLast(it => instanceId ? it.instanceId === instanceId : !knownIds.has(it.instanceId));
        if (started) {
            typedInputs.set(started.instanceId, this._started.input);
            this._started = null;
            this._starting = false;
            this.composing = false;
            this._select(started.instanceId);
        }
    }

    // A quick run can end before the list shows it.
    async _followEnded(started) {
        if (instanceStorageEnabled && this._started === started) {
            const { result: instances } = await this.jsonRpc.listWorkflowInstances({ id: this.workflow.id });
            if (this._started === started) {
                this._followStarted(instances);
                this._updates.reload();
            }
        }
    }

    async _loadInstance(isCurrent) {
        const instanceId = this.instanceId;
        if (!instanceId) {
            this._instance = null;
            return;
        }
        const [instance, taskRuns] = await Promise.all([
            this.jsonRpc.findByWorkflowInstanceId({ instanceId }),
            this.jsonRpc.getTaskRuns({ instanceId }),
        ]);
        if (isCurrent() && this.instanceId === instanceId) {
            this._instance = instance.result;
            this._taskRuns = taskRuns.result;
        }
    }

    _open(instanceId) {
        this.composing = false;
        this._result = null;
        // Opening a run while another starts means the developer moved on: don't take them away from it.
        this._started = null;
        this._starting = false;
        this._select(instanceId);
        this._updates.reload();
    }

    _select(instanceId) {
        this.instanceId = instanceId;
        this.dispatchEvent(new CustomEvent('flow-run-selected', { detail: { instanceId } }));
    }

    _moveFocus(e) {
        const step = { ArrowUp: -1, ArrowLeft: -1, ArrowDown: 1, ArrowRight: 1 }[e.key];
        if (!step) {
            return;
        }
        e.preventDefault();
        const runs = [...this.renderRoot.querySelectorAll('.run')];
        const target = runs[runs.indexOf(e.target.closest('.run')) + step];
        if (target) {
            target.focus();
            this._open(target.dataset.id);
        }
    }

    // ---------- New run ----------

    async _loadSchema() {
        try {
            const { result } = await this.jsonRpc.getInputSchema({ id: this.workflow.id });
            this._schema = result ?? null;
        } catch (e) {
            console.error('Could not load the input schema', e);
        }
    }

    _compose(input) {
        this._input = input;
        this._result = null;
        this.composing = true;
    }

    _runAgain() {
        const { instanceId, input } = this._instance;
        const recorded = typeof input === 'string' ? input : JSON.stringify(input ?? {}, null, 2);
        this._compose(typedInputs.get(instanceId) ?? recorded);
    }

    async _start(input) {
        this._input = input;
        this._result = null;
        this._starting = true;
        this.composing = true;
        const started = { input, instanceId: null, knownIds: new Set(this._instances?.map(it => it.instanceId)) };
        this._started = started;
        let result;
        try {
            const { result: execution } = await this.jsonRpc.startWorkflow({ id: this.workflow.id, input });
            started.instanceId = execution.instanceId;
            this._updates?.reload();
            result = (await this.jsonRpc.getWorkflowResult({ executionId: execution.executionId })).result;
            await this._followEnded(started);
        } catch (e) {
            result = { error: e?.error?.message ?? String(e) };
        }
        // Once its timeline is on screen, the result is there.
        if (this._started === started) {
            this._started = null;
            this._starting = false;
            this._result = result;
        }
    }
}

customElements.define('qwc-flow-workflow-page', QwcFlowWorkflowPage);
