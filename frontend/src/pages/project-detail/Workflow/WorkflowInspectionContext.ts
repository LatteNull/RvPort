import { createContext } from 'react'

export const WorkflowInspectionContext = createContext<ReadonlySet<string>>(new Set())
