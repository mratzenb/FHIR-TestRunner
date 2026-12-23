import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { LatestOnly, debounce } from '../src/lib/latest';

function deferred<T>() {
  let resolve!: (value: T) => void;
  let reject!: (reason: unknown) => void;
  const promise = new Promise<T>((res, rej) => {
    resolve = res;
    reject = rej;
  });
  return { promise, resolve, reject };
}

describe('LatestOnly', () => {
  it('drops the answer of a task that a newer one has replaced', async () => {
    const latest = new LatestOnly();
    const slow = deferred<string>();
    const first = latest.run(() => slow.promise);
    const second = latest.run(() => Promise.resolve('new'));

    slow.resolve('old');

    expect(await second).toBe('new');
    expect(await first).toBeUndefined();
  });

  it('passes the error of the newest task and swallows the error of an older one', async () => {
    const latest = new LatestOnly();
    const old = deferred<string>();
    const first = latest.run(() => old.promise);
    const second = latest.run(() => Promise.reject(new Error('current')));

    old.reject(new Error('stale'));

    await expect(second).rejects.toThrow('current');
    expect(await first).toBeUndefined();
  });

  it('drops what is on its way when cancelled', async () => {
    const latest = new LatestOnly();
    const pending = deferred<string>();
    const run = latest.run(() => pending.promise);

    latest.cancel();
    pending.resolve('late');

    expect(await run).toBeUndefined();
  });
});

describe('debounce', () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  it('calls once, with the last arguments, when the calls have been quiet', () => {
    const fn = vi.fn();
    const debounced = debounce(fn, 100);

    debounced('a');
    vi.advanceTimersByTime(50);
    debounced('b');
    vi.advanceTimersByTime(99);
    expect(fn).not.toHaveBeenCalled();
    vi.advanceTimersByTime(1);

    expect(fn).toHaveBeenCalledExactlyOnceWith('b');
  });

  it('drops a call that is waiting when cancelled', () => {
    const fn = vi.fn();
    const debounced = debounce(fn, 100);

    debounced();
    debounced.cancel();
    vi.advanceTimersByTime(200);

    expect(fn).not.toHaveBeenCalled();
  });
});
