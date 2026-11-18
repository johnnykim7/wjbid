import { defineConfig } from 'vitest/config'

// 서버 없이 도는 화면 규칙 단위시험. 실제 서버를 부르는 가상 화면 시험(vitest.vtest.config.ts)과 나눠 둔다
export default defineConfig({
  test: {
    environment: 'node',
    include: ['src/**/*.test.ts'],
  },
})
