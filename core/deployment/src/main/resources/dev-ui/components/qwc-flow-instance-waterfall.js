import { LitElement, html, css } from 'lit';
import '@vaadin/button';
import '@vaadin/grid';
import '@vaadin/icon';
import '@vaadin/split-layout';
import '@vaadin/tabs';
import { columnBodyRenderer, columnHeaderRenderer } from '@vaadin/grid/lit.js';
import { notifier } from 'notifier';
import './qwc-flow-code-editor.js';
import { elapsed, formatDateTime, formatDuration, statusBadge } from './qwc-flow-instance-format.js';

const TABS = ['Input', 'Output', 'Error'];

/**
 * One workflow instance: its task runs on a shared timeline, and the payloads of the selected run
 * (or of the instance itself while no run is selected).
 */
export class QwcFlowInstanceWaterfall extends LitElement {

    static styles = css`
        :host {
            display: flex;
            flex-direction: column;
            height: 100%;
            min-height: 0;
        }

        .header {
            display: flex;
            flex-wrap: wrap;
            align-items: center;
            gap: 12px;
            padding: 8px;
        }

        .header .id {
            font-size: var(--lumo-font-size-s);
        }

        .id, .position {
            font-family: monospace;
            overflow-wrap: anywhere;
        }

        .secondary {
            color: var(--lumo-secondary-text-color);
            font-size: var(--lumo-font-size-s);
        }

        vaadin-split-layout {
            flex: 1 1 auto;
            min-height: 0;
        }

        vaadin-grid {
            height: 100%;
        }

        vaadin-grid::part(body-cell) {
            cursor: pointer;
        }

        .task {
            display: flex;
            align-items: center;
            gap: 4px;
        }

        .task .name {
            overflow: hidden;
            text-overflow: ellipsis;
        }

        .toggle {
            flex: none;
            width: 20px;
            height: 20px;
            padding: 0;
            border: none;
            border-radius: 3px;
            background: none;
            color: var(--lumo-secondary-text-color);
        }

        button.toggle {
            cursor: pointer;
        }

        button.toggle:hover {
            background: var(--lumo-contrast-10pct);
        }

        .toggle vaadin-icon {
            width: 12px;
            height: 12px;
        }

        .axis {
            display: flex;
            justify-content: space-between;
        }

        .timeline {
            display: flex;
            align-items: center;
            gap: 8px;
        }

        .track {
            position: relative;
            flex: 1 1 auto;
            height: 16px;
            background: var(--lumo-contrast-5pct);
            border-radius: 3px;
        }

        .bar {
            position: absolute;
            height: 100%;
            min-width: 2px;
            background: var(--lumo-primary-color);
            border-radius: 3px;
        }

        .bar.FAULTED {
            background: var(--lumo-error-color);
        }

        .bar.CANCELLED {
            background: var(--lumo-contrast-50pct);
        }

        .bar.RUNNING {
            opacity: 0.6;
        }

        .duration {
            width: 80px;
            text-align: right;
            font-size: var(--lumo-font-size-s);
        }

        .panel {
            display: flex;
            flex-direction: column;
            gap: 8px;
            padding: 8px 16px;
            overflow: auto;
        }

        .panel h3 {
            margin: 0;
        }

        .panel > * {
            flex: none;
        }

        .panel > qwc-flow-code-editor {
            flex: 1 0 200px;
        }

        .payload-bar {
            display: flex;
            align-items: center;
        }

        .payload-bar vaadin-tabs {
            flex: 1 1 auto;
            min-width: 0;
        }

        .copy {
            flex: none;
            margin: 0;
        }

        dl {
            display: grid;
            grid-template-columns: auto 1fr;
            gap: 4px 16px;
            margin: 0;
        }

        dt {
            color: var(--lumo-secondary-text-color);
        }

        dd {
            margin: 0;
        }
    `;

    static properties = {
        instance: { type: Object },
        taskRuns: { type: Array },
        now: { type: Number },
        _selectedId: { state: true },
        _tab: { state: true },
        _collapsed: { state: true },
    };

    constructor() {
        super();
        this.instance = null;
        this.taskRuns = [];
        this.now = Date.now();
        this._selectedId = null;
        this._tab = null;
        this._collapsed = new Set();
        this._onKeyDown = e => this._moveSelection(e);
    }

    connectedCallback() {
        super.connectedCallback();
        // Capture, so the grid does not also move its own focus.
        window.addEventListener('keydown', this._onKeyDown, true);
    }

    disconnectedCallback() {
        window.removeEventListener('keydown', this._onKeyDown, true);
        super.disconnectedCallback();
    }

    willUpdate(changed) {
        const previous = changed.get('instance');
        // The selected task and tab stay when another run opens, to compare the two. Only Error may not apply to it.
        if (previous && previous.instanceId !== this.instance.instanceId && this._tab === 'Error') {
            this._tab = null;
        }
    }

    render() {
        const instance = this.instance;
        return html`
            <div class="header">
                ${statusBadge(instance.status)}
                <span class="id">${instance.instanceId}</span>
                <span class="secondary">Started ${formatDateTime(instance.startTime)}</span>
                <span class="secondary">Duration ${formatDuration(elapsed(instance, this.now))}</span>
            </div>
            <vaadin-split-layout>
                <div style="width: 65%; min-width: 300px;">${this._renderRuns()}</div>
                <div class="panel" style="width: 35%; min-width: 250px;">${this._renderPanel()}</div>
            </vaadin-split-layout>
        `;
    }

    _renderRuns() {
        const total = Math.max(elapsed(this.instance, this.now), 1);
        const rows = this._rows();
        const selected = this._selectedRun() ?? rows[0];
        const repeated = this._repeatedPositions();
        const parents = new Set(rows.map(row => row.parentId));
        return html`
            <vaadin-grid
                    .items=${this._visible(rows)}
                    .itemIdPath=${'id'}
                    .selectedItems=${[selected]}
                    .activeItem=${selected}
                    @active-item-changed=${e => this._select(e.detail.value)}
                    theme="no-border row-stripes">
                <vaadin-grid-column
                        header="Task"
                        width="210px"
                        flex-grow="2"
                        resizable
                        ${columnBodyRenderer(run => html`
                            <div class="task" data-id=${run.id} style="padding-left: ${run.depth * 14}px">
                                ${parents.has(run.id) ? this._renderToggle(run) : html`<span class="toggle"></span>`}
                                <span class="name" title=${this._label(run, repeated)}>${this._label(run, repeated)}</span>
                            </div>
                        `, [this.taskRuns, this._collapsed])}>
                </vaadin-grid-column>
                <vaadin-grid-column
                        width="110px"
                        flex-grow="0"
                        header="Status"
                        ${columnBodyRenderer(run => statusBadge(run.status), [])}>
                </vaadin-grid-column>
                <vaadin-grid-column
                        width="220px"
                        flex-grow="3"
                        ${columnHeaderRenderer(() => html`
                            <div class="timeline">
                                <div style="flex: 1 1 auto;">
                                    <div>Timeline</div>
                                    <div class="axis secondary">
                                        <span>${total < 1000 ? '0 ms' : '0 s'}</span>
                                        <span>${formatDuration(Math.round(total / 2))}</span>
                                        <span>${formatDuration(total)}</span>
                                    </div>
                                </div>
                                <span class="duration">Duration</span>
                            </div>
                        `, [total])}
                        ${columnBodyRenderer(run => this._renderBar(run, total), [total])}>
                </vaadin-grid-column>
            </vaadin-grid>
        `;
    }

    _renderToggle(run) {
        const collapsed = this._collapsed.has(run.id);
        return html`
            <button class="toggle"
                    title=${collapsed ? 'Expand' : 'Collapse'}
                    aria-label="${collapsed ? 'Expand' : 'Collapse'} ${run.taskName}"
                    aria-expanded=${!collapsed}
                    @click=${() => this._toggle(run)}>
                <vaadin-icon icon="font-awesome-solid:${collapsed ? 'chevron-right' : 'chevron-down'}"></vaadin-icon>
            </button>
        `;
    }

    _toggle(row) {
        const collapsed = new Set(this._collapsed);
        if (!collapsed.delete(row.id)) {
            collapsed.add(row.id);
        }
        this._collapsed = collapsed;
        if (this._selectedId && !this._visible(this._rows()).some(it => it.id === this._selectedId)) {
            this._select(row);
        }
    }

    _rows() {
        const { instanceId, workflowName, status, startTime, endTime } = this.instance;
        const root = { id: instanceId, taskName: workflowName, depth: 0, status, startTime, endTime };
        return [root, ...this.taskRuns.map(run => ({
            ...run,
            depth: run.depth + 1,
            parentId: run.parentId ?? instanceId,
        }))];
    }

    _visible(rows) {
        // Parents come before their children, so one pass hides whole subtrees.
        const hidden = new Set();
        return rows.filter(row => {
            if (hidden.has(row.parentId) || this._collapsed.has(row.parentId)) {
                hidden.add(row.id);
                return false;
            }
            return true;
        });
    }

    _renderBar(run, total) {
        const duration = elapsed(run, this.now);
        const left = this._percent(run.startTime - this.instance.startTime, total);
        const width = Math.min(this._percent(duration, total), 100 - left);
        return html`
            <div class="timeline">
                <div class="track">
                    <div class="bar ${run.status}" style="left: min(${left}%, calc(100% - 2px)); width: ${width}%"></div>
                </div>
                <span class="duration">${formatDuration(duration)}</span>
            </div>
        `;
    }

    _percent(millis, total) {
        return Math.min(Math.max(millis / total * 100, 0), 100);
    }

    _renderPanel() {
        const run = this._selectedRun();
        const shown = run ?? this.instance;
        const tab = this._tab ?? (shown.status === 'FAULTED' ? 'Error' : 'Input');
        const text = this._textOf(shown, tab);
        return html`
            <h3>${run ? this._label(run, this._repeatedPositions()) : this.instance.workflowName}</h3>
            ${run ? this._renderRunFacts(run) : html`
                <span class="secondary">What the whole workflow received and returned. Select a task to see its own, or press ↑ and ↓ to move between them, → to open and ← to close.</span>
            `}
            <div class="payload-bar">
                <vaadin-tabs .selected=${TABS.indexOf(tab)}>
                    ${TABS.map(name => html`<vaadin-tab @click=${() => this._tab = name}>${name}</vaadin-tab>`)}
                </vaadin-tabs>
                <vaadin-button class="copy"
                               theme="tertiary small icon"
                               title="Copy to clipboard"
                               aria-label="Copy to clipboard"
                               ?disabled=${text === null}
                               @click=${() => this._copy(text)}>
                    <vaadin-icon icon="font-awesome-solid:copy"></vaadin-icon>
                </vaadin-button>
            </div>
            ${text === null
                ? html`<span class="secondary">None</span>`
                : html`
                    <qwc-flow-code-editor
                            readonly
                            label=${tab}
                            mode=${tab === 'Error' ? 'text' : 'json'}
                            .value=${text}>
                    </qwc-flow-code-editor>
                `}
        `;
    }

    _renderRunFacts(run) {
        return html`
            <dl>
                <dt>Status</dt><dd>${statusBadge(run.status)}</dd>
                <dt>Started</dt><dd>+${formatDuration(Math.max(run.startTime - this.instance.startTime, 0))}</dd>
                <dt>Duration</dt><dd>${formatDuration(elapsed(run, this.now))}</dd>
                <dt>Position</dt><dd class="position">${run.position}</dd>
            </dl>
        `;
    }

    _textOf(shown, tab) {
        if (tab === 'Error') {
            return [shown.errorType ?? shown.errorCode, shown.errorMessage].filter(Boolean).join('\n') || null;
        }
        const payload = tab === 'Input' ? shown.input : shown.output;
        return payload === null || payload === undefined ? null : JSON.stringify(this._unwrap(payload), null, 2);
    }

    // Agents record their scope as a string that holds JSON.
    _unwrap(payload) {
        if (typeof payload !== 'string' || !/^\s*[{[]/.test(payload)) {
            return payload;
        }
        try {
            return JSON.parse(payload);
        } catch {
            return payload;
        }
    }

    async _copy(text) {
        try {
            await navigator.clipboard.writeText(text);
            notifier.showSuccessMessage('Copied to clipboard');
        } catch (e) {
            // Browsers only offer the clipboard on localhost and HTTPS.
            console.error('Could not copy to the clipboard', e);
            notifier.showErrorMessage('Could not copy to the clipboard');
        }
    }

    _label(run, repeated) {
        return repeated.has(run.position) ? `${run.taskName} #${run.iteration}` : run.taskName;
    }

    _repeatedPositions() {
        const seen = new Set();
        const repeated = new Set();
        this.taskRuns.forEach(run => (seen.has(run.position) ? repeated : seen).add(run.position));
        return repeated;
    }

    _selectedRun() {
        return this.taskRuns.find(run => run.id === this._selectedId);
    }

    _shownId() {
        return this._selectedRun()?.id ?? this.instance.instanceId;
    }

    _select(row) {
        if (!row || row.id === this._shownId()) {
            return;
        }
        this._selectedId = row.id;
        if (row.status === 'FAULTED' || this._tab === 'Error') {
            this._tab = null;
        }
    }

    _moveSelection(e) {
        const isArrow = ['ArrowUp', 'ArrowDown', 'ArrowLeft', 'ArrowRight'].includes(e.key);
        if (!isArrow || e.altKey || e.ctrlKey || e.metaKey || e.shiftKey) {
            return;
        }
        const path = e.composedPath();
        const elsewhere = path[0] !== document.body && !path.includes(this);
        if (elsewhere || path.some(node => ['qwc-flow-code-editor', 'vaadin-tabs'].includes(node.localName))) {
            return;
        }
        e.preventDefault();
        e.stopPropagation();
        const rows = this._visible(this._rows());
        const current = rows.findIndex(row => row.id === this._shownId());
        const target = this._targetOf(e.key, rows, current);
        const index = Math.min(Math.max(target, 0), rows.length - 1);
        this._select(rows[index]);
        this._reveal(rows[index].id, index);
    }

    _targetOf(key, rows, current) {
        const row = rows[current];
        const collapsed = this._collapsed.has(row.id);
        const open = !collapsed && rows[current + 1]?.parentId === row.id;
        switch (key) {
            case 'ArrowUp':
                return current - 1;
            case 'ArrowDown':
                return current + 1;
            case 'ArrowRight':
                if (collapsed) {
                    this._toggle(row);
                    return current;
                }
                return current + 1;
            default:
                if (open) {
                    this._toggle(row);
                    return current;
                }
                return row.parentId ? rows.findIndex(it => it.id === row.parentId) : current;
        }
    }

    _reveal(id, index) {
        const grid = this.renderRoot.querySelector('vaadin-grid');
        const top = grid.querySelector('.axis').getBoundingClientRect().bottom;
        const bottom = grid.getBoundingClientRect().bottom;
        const row = [...grid.querySelectorAll('.task')].find(task => task.dataset.id === id)?.getBoundingClientRect();
        if (!row || row.top < top || row.bottom > bottom) {
            const last = index === grid.items.length - 1;
            grid.scrollToIndex(last ? index : Math.max(index - 3, 0));
        }
    }
}

customElements.define('qwc-flow-instance-waterfall', QwcFlowInstanceWaterfall);
