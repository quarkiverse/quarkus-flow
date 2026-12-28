import { html } from 'lit';
import 'qui-badge';

const BADGE_LEVELS = {
    COMPLETED: 'success',
    FAULTED: 'error',
    CANCELLED: 'warning',
    SUSPENDED: 'warning',
};

export function statusLabel(status) {
    return status.charAt(0) + status.slice(1).toLowerCase();
}

export function statusBadge(status) {
    return html`<qui-badge level="${BADGE_LEVELS[status] ?? 'contrast'}" small><span>${statusLabel(status)}</span></qui-badge>`;
}

export function formatDuration(millis) {
    if (millis < 1) {
        return '<1 ms';
    }
    if (millis < 1000) {
        return `${millis} ms`;
    }
    if (millis < 60_000) {
        return `${(millis / 1000).toFixed(2)} s`;
    }
    return `${Math.floor(millis / 60_000)} min ${Math.floor((millis % 60_000) / 1000)} s`;
}

export function formatDateTime(epochMillis) {
    return new Date(epochMillis).toLocaleString();
}

export function formatTime(epochMillis) {
    const date = new Date(epochMillis);
    const today = date.toDateString() === new Date().toDateString();
    return today
        ? date.toLocaleTimeString()
        : date.toLocaleString([], { month: 'numeric', day: 'numeric', hour: 'numeric', minute: '2-digit' });
}

export function elapsed(run, now) {
    return Math.max((run.endTime ?? now) - run.startTime, 0);
}
