import { HighlightStyle, syntaxHighlighting } from '@codemirror/language';
import { tags as t } from '@lezer/highlight';

/**
 * JSON and XML in colours that read on a light and on a dark page (the page follows the system's scheme), by `light-dark()`
 * – the default style of CodeMirror is for a light background only.
 */
export const highlighting = syntaxHighlighting(
  HighlightStyle.define([
    { tag: [t.propertyName, t.attributeName], color: 'light-dark(#0b5cad, #79b8ff)' },
    { tag: [t.string, t.attributeValue], color: 'light-dark(#0a6b3a, #7ee0a0)' },
    { tag: [t.number, t.bool, t.null, t.atom], color: 'light-dark(#a23b00, #ffb86c)' },
    { tag: [t.tagName, t.keyword], color: 'light-dark(#7b2fbf, #d2a8ff)' },
    { tag: [t.comment, t.angleBracket, t.punctuation, t.brace, t.bracket], color: 'GrayText' },
  ]),
);
