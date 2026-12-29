import React, {useState,useEffect,memo} from 'react'
import {createRoot} from 'react-dom/client'
import {GlassCard} from './vendor/glass-card'
import {GlassTabs} from './vendor/glass-tabs'
import {GlassButton} from './vendor/glass-button'
import {GlassTabBar} from './vendor/glass-tab-bar'

const paths = {
  home:'M3 11 12 3l9 8v9a1 1 0 0 1-1 1h-5v-7H9v7H4a1 1 0 0 1-1-1Z',
  nodes:'M5 19v-3m5 3v-7m5 7V8m5 11V4',
  profiles:'m2 7 10-5 10 5-10 5Zm0 5 10 5 10-5M2 17l10 5 10-5',
  console:'M4 5a2 2 0 0 1 2-2h3v7H4Zm11-2h3a2 2 0 0 1 2 2v2h-5ZM4 15h5v6H6a2 2 0 0 1-2-2Zm11-3h5v7a2 2 0 0 1-2 2h-3Z',
  sync:'M20 10A8.5 8.5 0 0 0 4 8m16-3v5h-5M4 14a8.5 8.5 0 0 0 16 2M4 19v-5h5',
  settings:'M9 4.6 10 2h4l1 2.6 2 .95 2.5-.55 2 3.5-1.9 2v3l1.9 2-2 3.5-2.5-.55-2 .95L14 22h-4l-1-2.6-2-.95-2.5.55-2-3.5 1.9-2v-3l-1.9-2 2-3.5 2.5.55ZM15.5 12a3.5 3.5 0 1 0-7 0 3.5 3.5 0 1 0 7 0',
  widget:'M3 5q0-2 2-2h14q2 0 2 2v4H3ZM3 14h6v7H5q-2 0-2-2Zm11 3.5h7M17.5 14v7',
  power:'M12 2v9M6.3 5.6a8.6 8.6 0 1 0 11.4 0',
  check:'m5 12 4 4L19 6', right:'m9 5 7 7-7 7', down:'M12 3v17m-7-7 7 7 7-7',up:'M12 21V4m-7 7 7-7 7 7',
  speed:'M4 18a9 9 0 1 1 16 0M12 14l5-6M11 14a1 1 0 1 0 2 0 1 1 0 1 0-2 0',
}
const Icon = ({name,size=22}) => <svg aria-hidden width={size} height={size} viewBox="0 0 24 24" fill="none"
  stroke="currentColor" strokeWidth={name==='nodes'?2.6:1.85} strokeLinecap="round" strokeLinejoin="round"><path d={paths[name]}/></svg>
const send=(action:string,value='')=>window.AsterNative.send(action,value)
const delay=(n:number,zh:boolean)=>n===65535?(zh?'超时':'Timeout'):n>0?n+' ms':'— ms'
const Value=({value})=>{const [number,unit]=value.split(' ');return <b>{number}<small> {unit}</small></b>}

// Let WebView commit an interactive frame before initializing the shared GPU engine.
// Avoid changing the hit target in the middle of a tap or a scroll.
function useGlassWhenIdle() {
  const [ready,enable]=useState(false)
  useEffect(()=>{
    let stopped=false, held=false, timer=0
    let last=performance.now()
    const activity=()=>{last=performance.now()}
    const down=()=>{held=true;activity()}
    const up=()=>{held=false;activity()}
    const attempt=()=>{
      if(stopped)return
      if(held||performance.now()-last<350||document.hidden){
        timer=window.setTimeout(attempt,180)
        return
      }
      enable(true)
      stop()
    }
    const stop=()=>{
      stopped=true
      clearTimeout(timer)
      window.removeEventListener('pointerdown',down)
      window.removeEventListener('pointerup',up)
      window.removeEventListener('pointercancel',up)
      window.removeEventListener('scroll',activity)
    }
    window.addEventListener('pointerdown',down,{passive:true})
    window.addEventListener('pointerup',up,{passive:true})
    window.addEventListener('pointercancel',up,{passive:true})
    window.addEventListener('scroll',activity,{passive:true})
    timer=window.setTimeout(()=>{
      if(window.requestIdleCallback)window.requestIdleCallback(attempt,{timeout:600})
      else attempt()
    },450)
    return stop
  },[])
  return ready
}
function PlainButton({material,surface,tint,...props}){return <button {...props}/>}
function PlainCard({surface,...props}){return <div {...props}/>}
function PlainTabs({options,value,onValueChange,className}){
  return <div className={className}>{options.map(({value:v,label})=>
    <button key={v} aria-pressed={v===value} onClick={()=>onValueChange(v)}>{label}</button>)}</div>
}
function PlainBar({items,value,onValueChange}){
  return <nav className="dock">{items.map(item=>
    <button role="tab" aria-selected={item.value===value} key={item.value} onClick={()=>onValueChange(item.value)}>
      {item.icon}{item.label}</button>)}</nav>
}

function Plot({status:s,zh,Card}) {
  const peak=Math.max(1,...s.series.flatMap(([,d,u])=>[d,u]))
  const line=(index:number)=>{
    let last=0,previous=0
    return s.series.map((p,i)=>{
      const x=320-p[0]/60000*320, y=68-p[index]/peak*61, mid=(last+x)/2
      const part=i?'C'+mid+','+previous+' '+mid+','+y+' '+x+','+y:'M'+x+','+y
      previous=y;last=x;return part
    }).join('')
  }
  return <Card surface="hybrid" className="stats">
    <div className="metrics">
      {[[zh?'下载':'Download',s.down,s.downloaded,'down'],[zh?'上传':'Upload',s.up,s.uploaded,'up'],[zh?'延迟':'Latency',delay(s.delay,zh),null,'speed']].map(([label,value,total,icon])=>
        <div key={icon}><span className={icon}><Icon name={icon} size={14}/>{label}</span><Value value={value}/>{total&&<small>{total}</small>}</div>)}
    </div>
    {s.ready&&<>
      <svg className="chart" viewBox="0 0 320 75" preserveAspectRatio="none" role="img" aria-label={zh?'实时流量':'Live traffic'}>
        {[8,38,68].map(y=><path key={y} d={'M0 '+y+'H320'} stroke="var(--line)" strokeDasharray="3 4"/>)}
        {['#007aff','#16b288'].map((color,i)=>{
          const d=line(i+1),id='fill'+i
          if(!d)return null
          return <g key={id}>
            <defs><linearGradient id={id} x2="0" y2="1"><stop stopColor={color} stopOpacity=".24"/><stop offset="1" stopColor={color} stopOpacity=".015"/></linearGradient></defs>
            <path d={d+'L320,68H'+(320-s.series[0][0]/60000*320)+'Z'} fill={'url(#'+id+')'}/>
            <path d={d} fill="none" stroke={color} strokeWidth="2" strokeLinecap="round"/>
            <circle cx="320" cy={68-s.series[s.series.length-1][i+1]/peak*61} r="3" fill={color}/>
          </g>
        })}
      </svg>
      <div className="axis"><small>{zh?'最近 60 秒':'Last 60 s'}</small><small>{zh?'峰值':'Peak'} {s.peak}</small></div>
    </>}
  </Card>
}

const Nodes=memo(function Nodes({p,zh,profile,Button}) {
  const [limit,more]=useState(24)
  const edge=React.useRef<HTMLDivElement>(null)
  useEffect(()=>{more(24)},[p?.active])
  useEffect(()=>{
    if(!edge.current)return
    const observer=new IntersectionObserver(([entry])=>{
      if(entry.isIntersecting)more(n=>n+24)
    },{rootMargin:'480px'})
    observer.observe(edge.current)
    return ()=>observer.disconnect()
  },[limit,p?.nodes?.length])
  if(!profile)return <div className="setup"><h2>{zh?'添加配置':'Add a profile'}</h2>
    <p>{zh?'导入订阅链接或本地文件，开始连接。':'Import a subscription or local file to connect.'}</p>
    <Button material="tinted" className="bg-[#007aff] text-white" onClick={()=>send('profiles')}>{zh?'导入配置':'Import profile'}</Button>
  </div>
  if(!p?.nodes?.length)return <p className="empty">{p?.error?(zh?'节点加载失败，请重试':'Unable to load nodes'):(zh?'连接后显示可用节点':'Connect to load nodes')}</p>
  return <section className="nodes">
    <div className="row"><h2>{zh?'代理节点':'Nodes'}</h2>
      {p.live&&<button className="test" disabled={p.testing} onClick={()=>send('test')}><Icon name="speed" size={17}/>{p.testing?(zh?'测速中…':'Testing…'):(zh?'测速':'Test')}</button>}
    </div>
    {p.groups.length>1&&<div className="groups">{p.groups.map(name=>
      <button key={name} aria-pressed={name===p.active} onClick={()=>send('group',name)}>{name}</button>)}</div>}
    {(!p.manual||!p.live)&&<p>{!p.manual?(zh?'自动选择节点':'Automatic selection'):(zh?'可预选下次连接的节点':'Choose a node for the next connection')}</p>}
    <div className="list">{p.nodes.slice(0,limit).map(n=>
      <button className="node" key={n.name} disabled={!p.manual||!!p.switching} aria-pressed={n.name===p.selected} onClick={()=>send('node',n.name)}>
        <span className="select">{p.selected===n.name&&<Icon name="check" size={15}/>}</span>
        <span className="name">{n.name}<small>{n.type}</small></span>
        <span className={n.delay===65535?'failed':n.delay>0&&n.delay<200?'fast':''}>{p.switching===n.name?(zh?'切换中…':'Switching…'):delay(n.delay,zh)}</span>
      </button>)}{limit<p.nodes.length&&<div ref={edge}/>}</div>
  </section>
})

function App(){
  const glass=useGlassWhenIdle()
  const Button=glass?GlassButton:PlainButton
  const Card=glass?GlassCard:PlainCard
  const Tabs=glass?GlassTabs:PlainTabs
  const Bar=glass?GlassTabBar:PlainBar
  const [data,set]=useState<any>({})
  const [page,go]=useState('home')
  const [mode,choose]=useState('rule')
  useEffect(()=>{
    window.asterUpdate=(patch)=>{
      if(patch.insets){
        document.documentElement.style.setProperty('--top',patch.insets.top+'px')
        document.documentElement.style.setProperty('--bottom',patch.insets.bottom+'px')
      }
      if(patch.status)choose(patch.status.mode)
      if('dark' in patch)document.documentElement.classList.toggle('dark',patch.dark)
      if('zh' in patch)document.documentElement.lang=patch.zh?'zh-CN':'en'
      set(current=>({...current,...patch}))
    }
    send('ready')
  },[])
  const {zh,status:s,proxies:p}=data
  if(!s)return data.retry?<button className="empty" onClick={()=>send('console')}>{zh?'打开控制台':'Dashboard'}</button>:null
  const busy=s.pending!==undefined||(!s.ready&&s.running)
  const status=data.retry?(zh?'正在重试':'Retrying'):s.pending===false?(zh?'正在断开':'Disconnecting'):busy?(zh?'正在连接':'Connecting'):s.ready?(zh?'已连接':'Connected'):(zh?'未连接':'Disconnected')
  const tabs=['home','nodes','profiles','console'].map((value,i)=>({value,icon:<Icon name={value}/>,
    label:(zh?['首页','节点','订阅','控制台']:['Home','Nodes','Profiles','Dashboard'])[i]}))
  function change(next:string) {
    if(next==='home'||next==='nodes'){go(next);window.scrollTo(0,0)}
    else send(next)
  }
  return <main className={glass?undefined:"first-frame"}>
    <header><h1>Vela</h1><div className="tools">
      {['sync','widget','settings'].map((name,i)=><Button key={name} surface="liquid" className={'tool '+(name==='sync'&&data.syncing?'spin':'')}
        disabled={name==='sync'&&data.syncing} onClick={()=>send(name)}
        aria-label={(zh?['更新订阅','添加桌面组件','设置']:['Update subscription','Add widget','Settings'])[i]}><Icon name={name}/></Button>)}
    </div></header>
    {page==='home'&&<>
      <section className={'hero '+(s.ready?'online ':'')+(busy?'busy':'')}>
        <div className="orb">
          <Button key={s.ready?'on':'off'} material={s.ready?'tinted':'clear'} className="power" surface="liquid" tint={s.ready?1:.13} disabled={s.pending!==undefined}
            aria-label={s.running?(zh?'断开':'Disconnect'):(zh?'连接':'Connect')} onClick={()=>send('power')}><Icon name="power"/></Button>
        </div>
        <h2 aria-live="polite">{status}</h2>
        <button className="route" onClick={()=>s.profile?change('nodes'):send('profiles')}><span>{s.profile?s.title:(zh?'选择配置':'Choose profile')}</span><Icon name="right" size={13}/></button>
      </section>
      <Tabs surface="liquid" size="lg" className="modes" aria-label={zh?'分流模式':'Mode'} value={mode}
        options={['rule','global','direct'].map((value,i)=>({value,label:(zh?['规则','全局','直连']:['Rule','Global','Direct'])[i]}))}
        onValueChange={next=>{choose(next);send('mode',next)}}/>
      {s.profile&&<Plot Card={Card} status={s} zh={zh}/>}
    </>}
    <Nodes Button={Button} p={p} zh={zh} profile={s.profile}/>
    <Bar aria-label={zh?'导航':'Navigation'} className="dock" surface="liquid" lens="liquid" value={page}
      items={tabs} tint={.74} blur={10} onValueChange={change}/>
  </main>
}
createRoot(document.getElementById('root')!).render(<App/>)
