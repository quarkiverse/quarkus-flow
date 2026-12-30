import { LitElement, html, css } from 'lit';
import '@vaadin/button';
import '@vaadin/icon';

/**
 * Header of a workflow's page: a Back button plus the workflow name, namespace, version and description.
 * The default slot holds what belongs at the end of the row.
 */
export class QwcFlowWorkflowHeader extends LitElement {
    static properties = {
        // WorkflowDefinitionId from backend: { namespace, name, version }
        workflowId: { type: Object },
        description: { type: String },
    };

    static styles = css`
        :host {
            display: flex;
            flex-wrap: wrap;
            align-items: center;
            gap: 4px 12px;
            padding: 4px 8px;
        }

        .workflow-name {
            margin: 0;
            font-size: var(--lumo-font-size-xl);
            overflow-wrap: anywhere;
        }

        .workflow-meta {
            flex: 1 1 0;
            min-width: 120px;
            overflow: hidden;
            text-overflow: ellipsis;
            white-space: nowrap;
            font-size: var(--lumo-font-size-s);
            color: var(--lumo-secondary-text-color);
        }
    `;

    constructor() {
        super();
        this.workflowId = null;
        this.description = '';
    }

    render() {
        const { namespace, name, version } = this.workflowId ?? {};
        const meta = [namespace, version, this.description].filter(Boolean).join(' · ');
        return html`
            <vaadin-button @click=${this._backAction} class="backButton">
                <vaadin-icon icon="font-awesome-solid:caret-left" slot="prefix"></vaadin-icon>
                Workflows
            </vaadin-button>
            <h2 class="workflow-name">${name}</h2>
            <span class="workflow-meta" title=${meta}>${meta}</span>
            <slot></slot>
        `;
    }

    _backAction() {
        this.dispatchEvent(new CustomEvent('flow-header-back'));
    }
}

customElements.define('qwc-flow-workflow-header', QwcFlowWorkflowHeader);
