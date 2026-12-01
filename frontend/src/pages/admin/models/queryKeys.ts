export const modelQueryKeys = {
  assignments: () => ['my-model-stage-assignments'] as const,
  runtimes: () => ['my-agent-runtimes'] as const,
  profilesState: () => ['my-model-profiles-state'] as const,
  profiles: () => ['my-model-profiles'] as const,
  probeRun: (id: string) => ['my-model-profile-agent-probe-run', id] as const
}
