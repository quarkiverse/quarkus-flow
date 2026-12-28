import { QwcHotReloadElement, html, css } from 'qwc-hot-reload-element';
import { JsonRpc } from 'jsonrpc';
import '@vaadin/grid';
import '@vaadin/button';
import '@vaadin/icon';
import { columnBodyRenderer } from '@vaadin/grid/lit.js';
import { workflowQuery } from './components/qwc-flow-workflow-link.js';
import './components/qwc-flow-workflow-page.js';

export class QwcFlow extends QwcHotReloadElement {
    jsonRpc = new JsonRpc(this);

    static styles = css`
       :host {
           display: block;
           height: 100%;
           min-height: 0;
       }

       .workflows {
           box-sizing: border-box;
           height: 100%;
           padding: 8px;
       }

       .workflows vaadin-grid {
           height: 100%;
       }

       .name {
           padding: 0;
           border: none;
           background: none;
           color: var(--lumo-primary-text-color);
           font: inherit;
           text-align: left;
           cursor: pointer;
       }

       .name:hover {
           text-decoration: underline;
       }
   `;

    static properties = {
        _workflows: { state: true },
        _open: { state: true }
    };

    constructor() {
        super();
        this._workflows = [];
        this._open = null;
    }

    render() {
        return this._open ? this._renderWorkflow() : this._renderWorkflowList();
    }

    async hotReload() {
        await this._loadWorkflows();
        if (this._open) {
            const { namespace, name, version } = this._open.workflow.id;
            const workflow = this._workflows.find(({ id }) =>
                id.namespace === namespace && id.name === name && id.version === version);
            if (workflow) {
                this._open = { ...this._open, workflow };
            } else {
                this._showWorkflows();
            }
        }
    }

    connectedCallback() {
        super.connectedCallback();
        this._loadWorkflows().then(() => this._openFromUrl());
    }

    async _loadWorkflows() {
        const { result } = await this.jsonRpc.getWorkflows();
        this._workflows = result;
    }

    _openFromUrl() {
        const query = new URLSearchParams(window.location.search);
        const workflow = this._workflows.find(({ id }) => id.name === query.get('name')
            && id.namespace === query.get('namespace') && id.version === query.get('version'));
        if (workflow) {
            this._openWorkflow(workflow, { instanceId: query.get('instance') });
        }
    }

    _renderWorkflow() {
        const { workflow, view, composing, instanceId } = this._open;
        return html`
            <qwc-flow-workflow-page
                    extensionName=${this.jsonRpc.getExtensionName()}
                    .workflow=${workflow}
                    .view=${view}
                    .composing=${composing}
                    .instanceId=${instanceId}
                    @flow-run-selected=${e => this._setUrl(workflowQuery(workflow.id, e.detail.instanceId))}
                    @flow-workflow-back=${this._showWorkflows}>
            </qwc-flow-workflow-page>
        `;
    }

    _renderWorkflowList() {
       return html`
           <div class="workflows">
               <vaadin-grid
                       .items=${this._workflows}
                       theme="no-border"
                       column-reordering-allowed
                       multi-sort>
                   <!-- Name is now id.name from WorkflowDefinitionId -->
                   <vaadin-grid-column
                           path="id.name"
                           header="Name"
                           auto-width
                           ${columnBodyRenderer(workflow => html`
                               <button class="name" title="Open the runs" @click=${() => this._openWorkflow(workflow)}>
                                   ${workflow.id.name}
                               </button>
                           `, [])}>
                   </vaadin-grid-column>
                   <!-- Optional: show namespace -->
                   <vaadin-grid-column
                           path="id.namespace"
                           header="Namespace"
                           auto-width>
                   </vaadin-grid-column>
                   <!-- Optional: show version -->
                   <vaadin-grid-column
                           path="id.version"
                           header="Version"
                           auto-width>
                   </vaadin-grid-column>
                   <!-- Description from WorkflowInfo -->
                   <vaadin-grid-column
                           path="description"
                           header="Description">
                   </vaadin-grid-column>
                   <vaadin-grid-column
                           header="Actions"
                           auto-width
                           ${columnBodyRenderer(workflow => html`
                               <vaadin-button @click=${() => this._openWorkflow(workflow, { view: 'diagram' })}
                                              id="see-${this._generateDiagramEditorId(workflow.id)}"
                                              title="View diagram">
                                   <vaadin-icon icon="font-awesome-solid:eye"></vaadin-icon>
                               </vaadin-button>
                               <vaadin-button id="play-${this._generateDiagramEditorId(workflow.id)}"
                                              @click=${() => this._openWorkflow(workflow, { composing: true })}
                                              title="Execute workflow">
                                   <vaadin-icon icon="font-awesome-solid:play"></vaadin-icon>
                               </vaadin-button>
                           `, [])}>
                   </vaadin-grid-column>
               </vaadin-grid>
           </div>
       `;
   }

    _generateDiagramEditorId(workflowId) {
        const { namespace, name, version } = workflowId;
        return 'diagramEditor-' + `${namespace.replaceAll('.', '-')}-${name.replaceAll('.', '-')}-${version.replaceAll('.', '-')}`;
    }

    _openWorkflow(workflow, { view = 'runs', composing = false, instanceId = null } = {}) {
        this._open = { workflow, view, composing, instanceId };
        this._setUrl(workflowQuery(workflow.id, instanceId));
    }

    _showWorkflows() {
        this._open = null;
        this._setUrl('');
    }

    _setUrl(query) {
        window.history.replaceState(window.history.state, '', window.location.pathname + query);
    }
}

customElements.define('qwc-flow-workflows', QwcFlow);
