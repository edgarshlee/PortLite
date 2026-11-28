import { useCallback, useEffect, useState } from 'react'
import { api, ApiError, type Port } from './api'

/** GET 요청 결과를 불러온다. path가 바뀌면 다시 불러오고, reload로 새로고침한다. */
export function useApi<T>(path: string) {
  const [result, setResult] = useState<{ path: string; version: number; data?: T; error?: ApiError }>()
  const [version, setVersion] = useState(0)

  useEffect(() => {
    let active = true
    api<T>(path)
      .then((result) => {
        if (!active) return
        setResult({ path, version, data: result })
      })
      .catch((error: ApiError) => {
        if (active) setResult((previous) => ({ path, version, error, data: previous?.path === path ? previous.data : undefined }))
      })
    return () => {
      active = false
    }
  }, [path, version])

  const reload = useCallback(() => setVersion((v) => v + 1), [])
  const current = result?.path === path ? result : undefined
  return {
    data: current?.data, error: current?.error, loading: current === undefined,
    refreshing: current !== undefined && current.version !== version, reload,
  }
}

let portCache: Promise<Port[]> | null = null

/** 항구 마스터는 거의 바뀌지 않으므로 탭당 한 번만 불러온다. */
export function usePorts(): Map<string, Port> {
  const [ports, setPorts] = useState<Map<string, Port>>(new Map())
  useEffect(() => {
    portCache ??= api<Port[]>('/api/ports').catch((e) => {
      portCache = null
      throw e
    })
    let active = true
    portCache.then((list) => active && setPorts(new Map(list.map((p) => [p.code, p])))).catch(() => {})
    return () => {
      active = false
    }
  }, [])
  return ports
}
