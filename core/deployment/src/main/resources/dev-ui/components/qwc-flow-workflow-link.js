/**
 * The query of the Workflows page that opens a workflow, and one of its runs when given.
 */
export function workflowQuery({ namespace, name, version }, instanceId) {
    const query = new URLSearchParams({ namespace, name, version });
    if (instanceId) {
        query.set('instance', instanceId);
    }
    return `?${query}`;
}
