import type { ConfirmationModalRequest, HeadlessSessionSnapshot } from '@aisuper/applet-web-runtime';
import message from '../../packages/applet-web-runtime/tests/session-message.json';

// Fails the type check when the Kotlin server sends a field that the web client does not know, or knows as another type.
// The layout is left out, because TypeScript reads "type" in a JSON file as any string.
message satisfies Omit<HeadlessSessionSnapshot, 'layout'>;
export const allKnown: [
  Exclude<keyof typeof message, keyof HeadlessSessionSnapshot>,
  Exclude<keyof typeof message.modal, keyof ConfirmationModalRequest>
] extends [never, never] ? true : false = true;
