import { QwcHotReloadElement, html, css } from 'qwc-hot-reload-element';
import { JsonRpc } from 'jsonrpc';
import { instanceStorageEnabled } from 'build-time-data';
import '@vaadin/grid';
import '@vaadin/icon';
import '@vaadin/select';
import '@vaadin/text-field';
import { columnBodyRenderer } from '@vaadin/grid/lit.js';
import { InstanceUpdates } from './components/qwc-flow-instance-updates.js';
import { elapsed, formatDateTime, formatDuration, statusBadge, statusLabel } from './components/qwc-flow-instance-format.js';
import { workflowQuery } from './components/qwc-flow-workflow-link.js';

const ANY_STATUS = 'ANY';

export class QwcFlowInstances extends QwcHotReloadElement {
    jsonRpc = new JsonRpc(this);

    static styles = css`
        :host {
            display: flex;
            flex-direction: column;
            height: 100%;
            min-height: 0;
        }

        vaadin-grid {
            flex: 1 1 auto;
            min-height: 0;
        }

        .filters {
            display: flex;
            flex-wrap: wrap;
            align-items: center;
            gap: 8px;
            padding: 8px 16px;
        }

        .filters vaadin-text-field {
            width: 280px;
        }

        .count {
            color: var(--lumo-secondary-text-color);
            font-size: var(--lumo-font-size-s);
        }

        .message {
            padding: 16px;
            color: var(--lumo-secondary-text-color);
        }

        .id {
            color: var(--lumo-primary-text-color);
            font-family: monospace;
        }
    `;

    static properties = {
        _instances: { state: true },
        _name: { state: true },
        _status: { state: true },
    };

    constructor() {
        super();
        this._instances = null;
        const query = new URLSearchParams(window.location.search);
        this._name = query.get('name') ?? '';
        this._status = query.get('status') ?? ANY_STATUS;
        if (instanceStorageEnabled) {
            this._updates = new InstanceUpdates(this, () => this.jsonRpc);
        }
    }

    hotReload() {
        // A live reload drops the subscription and empties the store.
        this._updates?.restart();
    }

    render() {
        if (!instanceStorageEnabled) {
            return html`
                <div class="message">
                    Instances are not recorded. Remove
                    <code>quarkus.flow.devui.backend.storage.enabled=false</code> and restart.
                </div>
            `;
        }
        if (this._instances?.length === 0) {
            return html`<div class="message">No workflow instance has run since the application started.</div>`;
        }
        const now = this._updates.now;
        const instances = this._filtered();
        return html`
            ${this._renderFilters(instances)}
            ${this._instances && instances.length === 0
                ? html`<div class="message">No instance matches this search.</div>`
                : ''}
            <vaadin-grid ?hidden=${this._instances && instances.length === 0}
                    .items=${instances} .itemIdPath=${'instanceId'} theme="no-border row-stripes">
                <vaadin-grid-column
                        header="Status"
                        width="130px"
                        flex-grow="0"
                        ${columnBodyRenderer(instance => statusBadge(instance.status), [])}>
                </vaadin-grid-column>
                <vaadin-grid-column path="workflowId.name" header="Workflow" resizable></vaadin-grid-column>
                <vaadin-grid-column
                        header="Instance"
                        resizable
                        ${columnBodyRenderer(instance => html`
                            <a class="id" href="workflows${workflowQuery(instance.workflowId, instance.instanceId)}">${instance.instanceId}</a>
                        `, [])}>
                </vaadin-grid-column>
                <vaadin-grid-column
                        header="Started"
                        ${columnBodyRenderer(instance => formatDateTime(instance.startTime), [])}>
                </vaadin-grid-column>
                <vaadin-grid-column
                        header="Duration"
                        width="130px"
                        flex-grow="0"
                        ${columnBodyRenderer(instance => formatDuration(elapsed(instance, now)), [now])}>
                </vaadin-grid-column>
            </vaadin-grid>
        `;
    }

    _renderFilters(instances) {
        const statuses = new Set(this._instances?.map(it => it.status));
        if (this._status !== ANY_STATUS) {
            statuses.add(this._status);
        }
        const items = [
            { label: 'Any status', value: ANY_STATUS },
            ...[...statuses].sort().map(status => ({ label: statusLabel(status), value: status })),
        ];
        return html`
            <div class="filters">
                <vaadin-text-field
                        aria-label="Search by workflow name"
                        placeholder="Search by workflow name"
                        clear-button-visible
                        .value=${this._name}
                        @value-changed=${e => this._filter({ name: e.detail.value })}>
                    <vaadin-icon slot="prefix" icon="font-awesome-solid:magnifying-glass"></vaadin-icon>
                </vaadin-text-field>
                <vaadin-select
                        aria-label="Status"
                        .items=${items}
                        .value=${this._status}
                        @value-changed=${e => this._filter({ status: e.detail.value })}>
                </vaadin-select>
                <span class="count" role="status">${instances.length} of ${this._instances?.length ?? 0}</span>
            </div>
        `;
    }

    _filtered() {
        const name = this._name.trim().toLowerCase();
        return (this._instances ?? []).filter(it => it.workflowId.name.toLowerCase().includes(name)
            && (this._status === ANY_STATUS || it.status === this._status));
    }

    _filter({ name = this._name, status = this._status }) {
        this._name = name;
        this._status = status || ANY_STATUS;
        const query = new URLSearchParams();
        if (this._name) {
            query.set('name', this._name);
        }
        if (this._status !== ANY_STATUS) {
            query.set('status', this._status);
        }
        // In the URL, so that the browser's Back returns from a run to the same search.
        const search = query.size > 0 ? `?${query}` : '';
        window.history.replaceState(window.history.state, '', window.location.pathname + search);
    }

    hasRunning() {
        return Boolean(this._instances?.some(it => !it.endTime));
    }

    async loadInstances(isCurrent) {
        const { result } = await this.jsonRpc.listInstanceSummaries();
        if (isCurrent()) {
            this._instances = result;
        }
    }

}

customElements.define('qwc-flow-instances', QwcFlowInstances);
