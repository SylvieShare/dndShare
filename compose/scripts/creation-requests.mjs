// Keep request checks strict while allowing the per-draft UUID to vary.
const route=/^\/handbook\/creations\/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\/(items|suggest\/\d+)$/

export function createdResource(record){
  if(!record.startsWith('PUT '))return null
  return route.exec(record.slice(4))?.[1]??null
}

export function creationResponse(response,url,resource='items'){
  const address=new URL(response.url())
  return address.origin===new URL(url).origin && address.pathname.startsWith('/api/') &&
    createdResource(response.request().method()+' '+address.pathname.slice(4))===resource
}
