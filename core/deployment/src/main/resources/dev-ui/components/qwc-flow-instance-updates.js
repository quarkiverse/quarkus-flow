/**
 * Lit controller that keeps a page current with the recorded instances: it loads when the page opens,
 * whenever a relevant instance changes, and when the window gets the focus.
 *
 * The host implements loadInstances(isCurrent, changedIds), hasRunning() and, optionally, isRelevant(instanceId).
 */
export class InstanceUpdates {

    constructor(host, jsonRpc) {
        this.now = Date.now();
        this._host = host;
        this._jsonRpc = jsonRpc;
        this._restart = () => this.restart();
        host.addController(this);
    }

    hostConnected() {
        this._start();
        // The Dev UI server tracks subscriptions by message id only, so another tab can end this one's.
        window.addEventListener('focus', this._restart);
    }

    hostDisconnected() {
        window.removeEventListener('focus', this._restart);
        this._stop();
    }

    restart() {
        this._stop();
        this._start();
    }

    async reload() {
        const loader = this._loader;
        if (!loader) {
            return;
        }
        if (loader.loading) {
            loader.again = true;
            return;
        }
        loader.loading = true;
        do {
            loader.again = false;
            const changedIds = loader.changedIds;
            loader.changedIds = new Set();
            try {
                await this._host.loadInstances(() => loader === this._loader, changedIds);
            } catch (e) {
                console.error('Could not load the workflow instances', e);
            }
            this.now = Date.now();
        } while (loader.again && loader === this._loader);
        loader.loading = false;
        this._host.requestUpdate();
    }

    _start() {
        // A request in flight when the server restarts is never answered, so each start gets its own loading state.
        this._loader = { loading: false, again: false, changedIds: new Set() };
        // Subscribe before the first load, so no change falls between the two.
        this._changes = this._jsonRpc().streamInstanceChanges().onNext(({ result }) => {
            const relevant = result.filter(id => this._host.isRelevant?.(id) ?? true);
            if (relevant.length > 0) {
                relevant.forEach(id => this._loader?.changedIds.add(id));
                this.reload();
            }
        });
        this._clock = setInterval(() => this._tick(), 1000);
        this.reload();
    }

    _stop() {
        this._changes?.cancel();
        this._changes = null;
        this._loader = null;
        clearInterval(this._clock);
    }

    _tick() {
        if (this._host.hasRunning()) {
            this.now = Date.now();
            this._host.requestUpdate();
        }
    }
}
