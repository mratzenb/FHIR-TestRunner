/**
 * Runs one task at a time of interest: when a newer task is started, the answer of an older one is dropped. Live
 * evaluation fires on every keystroke, and a slow answer to an earlier expression must never replace the answer to the
 * one that is on the screen.
 */
export class LatestOnly {
  private current = 0;

  /** The result, or `undefined` if a newer task was started in the meantime. */
  async run<T>(task: () => Promise<T>): Promise<T | undefined> {
    const mine = ++this.current;
    try {
      const result = await task();
      return mine === this.current ? result : undefined;
    } catch (e) {
      if (mine === this.current) throw e;
      return undefined;
    }
  }

  /** Drops whatever is on its way. */
  cancel(): void {
    this.current++;
  }
}

/** A function that runs once the calls have been quiet for `ms`; `cancel` drops a call that is waiting. */
export function debounce<A extends unknown[]>(fn: (...args: A) => void, ms: number): ((...args: A) => void) & { cancel(): void } {
  let timer: ReturnType<typeof setTimeout> | undefined;
  const debounced = (...args: A): void => {
    if (timer !== undefined) clearTimeout(timer);
    timer = setTimeout(() => {
      timer = undefined;
      fn(...args);
    }, ms);
  };
  debounced.cancel = (): void => {
    if (timer !== undefined) clearTimeout(timer);
    timer = undefined;
  };
  return debounced;
}
