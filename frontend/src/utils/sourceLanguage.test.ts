import { describe, expect, it } from 'vitest'

import { sourceLanguage } from './sourceLanguage'
describe('source language', () => {
  it.each([
    ['main.c', 'cpp'],
    ['dir/FILE.HPP', 'cpp'],
    ['a.json', 'json'],
    ['build.sh', 'shell'],
    ['dir/configure', 'shell'],
    ['Makefile.am', 'plaintext'],
    ['CMakeLists.txt', 'plaintext'],
    ['README.md', 'plaintext'],
    ['', 'plaintext']
  ])('selects the registered language for %s', (path, language) => {
    expect(sourceLanguage(path)).toBe(language)
  })
})
