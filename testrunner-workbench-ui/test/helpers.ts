import { vi } from 'vitest';
import type { ApiClient } from '../src/api/client';

/** Waits for the update of `element` and of whatever its promises started: the answers of a mocked API arrive in microtasks. */
export async function flush(element?: { updateComplete: Promise<unknown> }): Promise<void> {
  for (let i = 0; i < 4; i++) {
    if (vi.isFakeTimers()) await vi.advanceTimersByTimeAsync(0);
    else await new Promise((resolve) => setTimeout(resolve, 0));
    await element?.updateComplete;
  }
}

export function mount<T extends HTMLElement>(tag: string, props: Partial<T> = {}): T {
  const element = document.createElement(tag) as T;
  Object.assign(element, props);
  document.body.appendChild(element);
  return element;
}

/** An API of which only the named methods exist; calling another is a failure of the test, not of the view. */
export function fakeApi(methods: Record<string, unknown>): ApiClient {
  return methods as unknown as ApiClient;
}

function roots(node: ParentNode): ParentNode[] {
  const found: ParentNode[] = [node];
  const visit = (parent: ParentNode): void => {
    parent.querySelectorAll('*').forEach((child) => {
      if (child.shadowRoot) {
        found.push(child.shadowRoot);
        visit(child.shadowRoot);
      }
    });
  };
  const own = (node as Element).shadowRoot;
  if (own) {
    found.push(own);
    visit(own);
  }
  visit(node);
  return found;
}

/** Every element that matches, in the shadow trees below `element` and its own. */
export function findAll<T extends Element = HTMLElement>(element: ParentNode, selector: string): T[] {
  return roots(element).flatMap((root) => [...root.querySelectorAll<T>(selector)]);
}

export function find<T extends Element = HTMLElement>(element: ParentNode, selector: string): T | undefined {
  return findAll<T>(element, selector)[0];
}

/** The text on show below `element`, shadow trees included, blanks squeezed; the boundary of an element is a blank. */
export function textOf(element: Element): string {
  let out = '';
  const visit = (node: Node): void => {
    if (node.nodeType === Node.TEXT_NODE) out += node.textContent ?? '';
    if (node instanceof Element) out += ' ';
    if (node instanceof Element && node.shadowRoot) node.shadowRoot.childNodes.forEach(visit);
    node.childNodes.forEach(visit);
    if (node instanceof Element) out += ' ';
  };
  visit(element);
  return out.replace(/\s+/g, ' ').trim();
}

export function typeInto(input: HTMLInputElement | HTMLTextAreaElement, value: string): void {
  input.value = value;
  input.dispatchEvent(new Event('input', { bubbles: true }));
}

export function choose(select: HTMLSelectElement, value: string): void {
  select.value = value;
  select.dispatchEvent(new Event('change', { bubbles: true }));
}

export function tick(box: HTMLInputElement, on = true): void {
  box.checked = on;
  box.dispatchEvent(new Event('change', { bubbles: true }));
}

export function deferred<T>() {
  let resolve!: (value: T) => void;
  let reject!: (error: unknown) => void;
  const promise = new Promise<T>((res, rej) => {
    resolve = res;
    reject = rej;
  });
  return { promise, resolve, reject };
}
