// Runs inside app.asana.com only, before Asana's own page. boldly.read and
// boldly.act say what this plugin answers. Asana's site talks to the same
// /api/1.0 that its API documents, with the sign-in already in the page,
// so no key is needed.
const api = async (path, init = {}) => {
  const r = await fetch('/api/1.0' + path, {
    credentials: 'include',
    ...init,
    headers: { 'Content-Type': 'application/json', 'X-Allow-Asana-Client': '1', ...(init.headers || {}) }
  })
  if (r.status === 401 || r.status === 403) throw new Error('signin')
  if (!r.ok) throw new Error('Asana said ' + r.status)
  return (await r.json()).data
}

boldly.read('mine', async () => {
  const me = await api('/users/me?opt_fields=workspaces.name')
  const items = []
  for (const ws of me.workspaces || []) {
    const list = await api('/users/me/user_task_list?workspace=' + ws.gid)
    const tasks = await api('/user_task_lists/' + list.gid + '/tasks?completed_since=now&limit=50&opt_fields=name,due_on,permalink_url')
    for (const t of tasks) items.push({ id: t.gid, title: t.name, due: t.due_on || '', link: t.permalink_url || '', where: ws.name })
  }
  items.sort((a, b) => (a.due || '9999').localeCompare(b.due || '9999'))
  return { items }
})

boldly.act('done', async ({ task }) => {
  if (!/^[0-9]+$/.test(String(task))) throw new Error('That is not an Asana task')
  const t = await api('/tasks/' + task + '?opt_fields=name', {
    method: 'PUT',
    body: JSON.stringify({ data: { completed: true } })
  })
  return { done: true, title: t.name }
})
