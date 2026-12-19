import js from '@eslint/js';
import tseslint from 'typescript-eslint';
import prettier from 'eslint-config-prettier';

export default tseslint.config(
  {
    ignores: [
      'dist/',
      'coverage/',
      'node_modules/',
      'fixtures-private/',
      'training/',
      'public/',
      'android/**/build/',
      'android/.gradle/',
    ],
  },
  js.configs.recommended,
  // Type-aware rules (e.g. no-floating-promises) matter for async camera/worker/model code.
  ...tseslint.configs.strictTypeChecked,
  {
    languageOptions: {
      parserOptions: { projectService: true, tsconfigRootDir: import.meta.dirname },
    },
  },
  // Plain JS config files aren't in tsconfig, so skip type-aware linting for them.
  { files: ['**/*.{js,mjs,cjs}'], ...tseslint.configs.disableTypeChecked },
  {
    // CLAUDE.md: no `any` in track/ or game/. strict already errors on it; this pins the rule
    // so loosening the global config can't silently relax these folders.
    files: ['src/track/**/*.ts', 'src/game/**/*.ts'],
    rules: { '@typescript-eslint/no-explicit-any': 'error' },
  },
  prettier,
);
