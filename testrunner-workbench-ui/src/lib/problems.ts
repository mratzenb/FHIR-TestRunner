import { ApiError } from '../api/client';

/** What to show for a failure: a title and what is wrong, one message each. */
export interface Failure {
  title: string;
  messages: string[];
  kind: string;
}

/** An error of any kind as something a person can read; the API's problems keep what the workbench said. */
export function describeError(error: unknown): Failure {
  if (error instanceof ApiError) {
    const messages = error.problems.length > 0 ? error.problems : [error.message];
    switch (error.kind) {
      case 'unauthorized':
        return { kind: error.kind, title: 'Not signed in', messages: ['Open the link the workbench printed at start; it carries the access token.'] };
      case 'forbidden-host':
      case 'forbidden-origin':
        return { kind: error.kind, title: 'Refused', messages };
      case 'server-unreachable':
        return { kind: error.kind, title: 'The server does not answer', messages: error.requestId ? [...messages, `The request is ${error.requestId} in the communication log.`] : messages };
      case 'generation-active':
        return { kind: error.kind, title: 'Another generation is running', messages: ['Wait for it to end, or cancel it, then start this one.', ...messages] };
      case 'run-active':
        return { kind: error.kind, title: 'Another run is running', messages: ['Wait for it to end, or cancel it, then start this one.', ...messages] };
      default:
        return { kind: error.kind, title: titleOf(error.kind), messages };
    }
  }
  return { kind: 'internal', title: 'Something went wrong', messages: [error instanceof Error ? error.message : String(error)] };
}

function titleOf(kind: string): string {
  const words = kind.replace(/-/g, ' ');
  return words.charAt(0).toUpperCase() + words.slice(1);
}
