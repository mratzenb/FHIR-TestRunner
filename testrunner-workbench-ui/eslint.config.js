import js from '@eslint/js';
import { defineConfig } from 'eslint/config';
import globals from 'globals';
import tseslint from 'typescript-eslint';

export default defineConfig(
  { ignores: ['target/**', 'node_modules/**', 'node/**', 'src/api/schema.d.ts'] },
  js.configs.recommended,
  tseslint.configs.recommended,
  { files: ['src/**/*.ts', 'test/**/*.ts'], languageOptions: { globals: globals.browser } },
  { files: ['scripts/**/*.mjs', 'vite.config.ts', 'eslint.config.js'], languageOptions: { globals: globals.node } },
  {
    rules: {
      // the page's CSP forbids eval (ADR-0031); nothing here may need it
      'no-eval': 'error',
      'no-new-func': 'error',
      'no-implied-eval': 'error',
    },
  },
);
