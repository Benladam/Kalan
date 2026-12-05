'use strict';
const $ = id => document.getElementById(id);
const paths = {
  search:'M16 16l5 5 M18 10a8 8 0 1 1-16 0 8 8 0 1 1 16 0',
  bookmark:'M6 3h12v18l-6-4-6 4z',
  route:'M5 18c0-4 14-1 14-7 0-4-10 0-10-4 M7 5a2 2 0 1 0 4 0 2 2 0 1 0-4 0 M3 20a2 2 0 1 0 4 0 2 2 0 1 0-4 0',
  apps:'M3 3h7v7H3z M14 3h7v7h-7z M3 14h7v7H3z M14 14h7v7h-7z',
  device:'M6 6h12v12H6z M9 2v4 M15 2v4 M9 18v4 M15 18v4 M2 9h4 M2 15h4 M18 9h4 M18 15h4 M10 10h4v4h-4z',
  theme:'M20 12a8 8 0 1 1-16 0 8 8 0 1 1 16 0 M12 4v16 M12 7a5 5 0 0 1 0 10',
  map:'M3 5l6-2 6 3 6-2v15l-6 2-6-3-6 2z M9 3v15 M15 6v15',
  pin:'M19 10c0 5-7 11-7 11S5 15 5 10a7 7 0 1 1 14 0z M14.2 10a2.2 2.2 0 1 1-4.4 0 2.2 2.2 0 1 1 4.4 0',
  cross:'M20 12a8 8 0 1 1-16 0 8 8 0 1 1 16 0 M12 2v4 M12 18v4 M2 12h4 M18 12h4 M13 12a1 1 0 1 1-2 0 1 1 0 1 1 2 0',
  layers:'M3 8l9-5 9 5-9 5z M3 12l9 5 9-5 M3 16l9 5 9-5',
  external:'M13 4h7v7 M20 4L10 14 M10 6H5v14h14v-6',
  play:'M7 4l13 8-13 8z', stop:'M6 6h12v12H6z',
  sliders:'M3 7h8 M15 7h6 M3 17h4 M11 17h10 M11 4v6 M7 14v6',
  shield:'M12 2l8 3v6c0 5-4 9-8 11-4-2-8-6-8-11V5z M8 12l3 3 5-6',
  power:'M12 2v10 M7 5a8 8 0 1 0 10 0'
};
function icon(node,name) {
  node.innerHTML = '<svg aria-hidden="true" viewBox="0 0 24 24"><path d="'+paths[name]+'"/></svg>';
}
document.querySelectorAll('[data-icon]').forEach(n=>icon(n,n.dataset.icon));
let state, map, tiles, marker, layerName, currentPage, follow = false;
const labels={plan:'Plan',night:'Nuit',aerial:'Aérien IGN'};
function init(s) {
  map=L.map('map',{zoomControl:false,attributionControl:false,minZoom:2,maxZoom:19,worldCopyJump:true}).setView([s.lat,s.lon],s.zoom);
  marker=L.marker([s.lat,s.lon],{keyboard:false,icon:L.divIcon({className:'pin',html:'<span class="pinbody"></span>',iconSize:[34,34],iconAnchor:[17,33]})}).addTo(map);
  map.on('click',e=>{const p=e.latlng.wrap(); if(!window.addRoutePoint(p))Kalan.point(p.lat,p.lng);});
  map.on('contextmenu',e=>{const p=e.latlng.wrap();if(!window.addRoutePoint(p))Kalan.point(p.lat,p.lng);});
  window.drawRoute();map.on('dragstart',()=>{follow=false;});
  map.on('zoomend',()=>Kalan.zoom(map.getZoom()));
  if(window.ResizeObserver) new ResizeObserver(()=>map.invalidateSize({pan:false})).observe($('map'));
}
let blueDot, accuracyRing, centerOnReading=false, desktopWatch=null, computerFix=null, browserFix=null;
let computerTimer, desktopError='';
function chooseReading(s){
  if(!window.desktopKalan)return s.observed;
  if(s.gps)return s.browserOpen && browserFix && Date.now()-browserFix.time<5000 ? browserFix : null;
  return computerFix;
}
function showReading(s){
  const fix=chooseReading(s);
  const label=$('readingStatus');
  if(!fix || !Number.isFinite(fix.lat) || !Number.isFinite(fix.lon)){
    blueDot?.remove();accuracyRing?.remove();
    label.textContent=window.desktopKalan && s.gps?'Point bleu en attente de la position du navigateur Kalan.':
      desktopError || (s.locationAllowed?'Point bleu en attente d’une position récente.':'Utilise le bouton bleu pour afficher ta position.');
    return;
  }
  const pos=[fix.lat,fix.lon];
  if(!blueDot){
    accuracyRing=L.circle(pos,{weight:1,color:'#165cbd',fillOpacity:.09,interactive:false});
    blueDot=L.circleMarker(pos,{pane:'tooltipPane',radius:7,color:'#fff',weight:3,fillColor:'#1675e8',fillOpacity:1,interactive:false});
  }
  accuracyRing.setLatLng(pos).setRadius(Math.max(0,fix.accuracy||0)).addTo(map);
  blueDot.setLatLng(pos).addTo(map);
  const source=window.desktopKalan?(s.gps?'navigateur Kalan':'Windows'):(fix.mock?'position simulée reçue':'position Android reçue');
  label.textContent='Point bleu · '+source+' · '+fix.lat.toFixed(5)+'°, '+fix.lon.toFixed(5)+'°'+(fix.accuracy?' · ± '+Math.round(fix.accuracy)+' m':'')+(Number.isFinite(fix.altitude)?' · altitude '+Math.round(fix.altitude)+' m':'');
  if(centerOnReading){map.panTo(pos);centerOnReading=false;}
}
window.browserReading=fix=>{browserFix=fix;if(state)showReading(state);};
$('myPosition').onclick=()=>{
  centerOnReading=true;
  if(!window.desktopKalan){Kalan.action('observe');showReading(state);return;}
  if(state.gps){Kalan.readBrowser();showReading(state);return;}
  if(desktopWatch===null && navigator.geolocation){
    desktopWatch=navigator.geolocation.watchPosition(p=>{
      clearTimeout(computerTimer);desktopError='';
      computerFix={lat:p.coords.latitude,lon:p.coords.longitude,accuracy:p.coords.accuracy,altitude:p.coords.altitude};
      computerTimer=setTimeout(()=>{computerFix=null;showReading(state);},30000);
      showReading(state);
    },()=>{
      navigator.geolocation.clearWatch(desktopWatch);desktopWatch=null;computerFix=null;
      desktopError='Position Windows indisponible. Vérifie l’autorisation de localisation.';showReading(state);
    },{enableHighAccuracy:true,maximumAge:0,timeout:15000});
  }
  showReading(state);
};
if(window.desktopKalan)setInterval(()=>{
  if(!document.hidden && currentPage==='atlas' && state?.gps && state.browserOpen)Kalan.readBrowser();
},1200);
function drawLayer(style, reload=false) {
  document.querySelector('.mapstage').classList.toggle('night',style==='night');
  $('styleLabel').textContent=labels[style];
  const aerial=style==='aerial', name=aerial?'aerial':'plan';
  if(name===layerName && !reload)return;
  if(tiles)map.removeLayer(tiles);
  layerName=name;
  $('tileError').hidden=true;
  const generation=++basemapGeneration;
  if(!aerial){
    tiles=null;
    $('credit').textContent='OpenFreeMap · OpenMapTiles · © OpenStreetMap';
    loadLocalizedMap(map, document.documentElement.lang, ()=>generation===basemapGeneration,
      layer=>{tiles=layer;}, ()=>drawRaster('plan-fr'));
    return;
  }
  drawRaster('aerial');
}
let basemapGeneration=0;
function drawRaster(name){
  $('credit').textContent=name==='aerial'?'© IGN · BD ORTHO':'© OpenStreetMap · OSM France';
  const layer=L.tileLayer('/tiles/'+name+'/{z}/{x}/{y}',{maxZoom:19,minZoom:2,keepBuffer:1,updateWhenIdle:true});
  let failed=false;
  layer.on('loading',()=>{failed=false;});
  layer.on('tileerror',()=>{failed=true;});
  layer.on('load',()=>{if(layer===tiles)$('tileError').hidden=!failed;});
  tiles=layer;
  layer.addTo(map);
}
function page(name, notify=true) {
  if(currentPage===name)return;
  releaseStick(); currentPage=name;
  $('atlas').hidden=name!=='atlas'; $('vpn').hidden=name!=='vpn'; $('device').hidden=name!=='device';
  document.querySelectorAll('nav button').forEach(button=>{
    const selected=button.dataset.page===name;
    button.classList.toggle('selected',selected);
    if(selected)button.setAttribute('aria-current','page');else button.removeAttribute('aria-current');
  });
  if(name==='atlas' && map)requestAnimationFrame(()=>map.invalidateSize());
  if(notify)Kalan.page(name);
}
window.updateKalan=function(s){
  const old=state;
  if(!s.browserOpen || !s.gps || old?.gps!==s.gps) browserFix=null;
  state=s;
  if(!map)init(s);
  page(s.tab,false);
  drawLayer(s.style);
  if(old && old.route!==s.route)drawLayer(s.style,true);
  showReading(s);
  marker.setLatLng([s.lat,s.lon]);window.refreshFeatures(s,old);
  if(follow && (!old||old.lat!==s.lat||old.lon!==s.lon)) {
    const p=map.latLngToContainerPoint(marker.getLatLng());
    if(!map.getSize().contains(p) || p.x<50 || p.y<45 || p.x>map.getSize().x-50 || p.y>map.getSize().y-45)map.panTo(marker.getLatLng(),{animate:false});
  }
  $('coords').textContent=s.lat.toFixed(5)+'°, '+s.lon.toFixed(5)+'°';
  $('gpsStatus').textContent=s.gps?'Simulation active':s.position==='Position réelle'?'Point sélectionné':s.position;
  $('gps').classList.toggle('active',s.gps);
  $('gps').querySelector('span').textContent=s.gps?'Arrêter la simulation':'Simuler cette position';
  if(!old||old.gps!==s.gps)icon($('gps').querySelector('b'),s.gps?'stop':'play');
  $('quickVpn').classList.toggle('on',s.route>0);
  $('quickVpn').querySelector('span').textContent=s.route>0?'Tor connecté':s.vpn?'VPN actif':'Tor déconnecté';
  $('vpnStatus').textContent=s.network;
  document.querySelector('.vpncard').classList.toggle('online',s.route>0);
  if(s.route>0 && s.exit && s.exit!==old?.exit) rememberLatency(s.exit);
  $('torMeters').hidden=!(s.route>0 && !window.desktopKalan);
  if($('torMeters').hidden) lastTraffic=null;
  $('exitInfo').textContent=s.exit || 'La connexion cherche une sortie dans la ville du repère.';
  $('chooseExit').hidden=s.vpn && s.route<=0;
  $('browse').hidden=!(window.desktopKalan && s.route>0);
  $('connect').querySelector('span').textContent=s.route>0?'Arrêter':s.vpn?'Annuler':'Me connecter';
  $('overlay').querySelector('strong').textContent=s.floating?'Désactiver':'Activer';
  document.querySelectorAll('[data-style]').forEach(b=>b.classList.toggle('chosen',b.dataset.style===s.style));
  document.querySelectorAll('[data-speed]').forEach(b=>b.classList.toggle('chosen',Number(b.dataset.speed)===s.speed));
};
function openPanel(id,title) {
  releaseStick();
  for(const panel of $('sheet').children)if(panel.id)panel.hidden=panel.id!==id;
  $('sheetTitle').textContent=title;
  $('sheet').showModal();
}
function manual(){
  $('invalid').hidden=true; $('lat').value=state.lat.toFixed(6); $('lon').value=state.lon.toFixed(6);
  openPanel('manualPanel','Coordonnées');
}
$('manual').onclick=manual; $('coords').onclick=manual;
$('manualPanel').onsubmit=e=>{
  e.preventDefault();
  function decimal(input){const v=input.value.trim().replace(',','.');return /^[+-]?(?:\d+(?:\.\d*)?|\.\d+)$/.test(v)?Number(v):NaN;}
  const a=decimal($('lat')),b=decimal($('lon'));
  if(!Number.isFinite(a)||!Number.isFinite(b)||Math.abs(a)>90||Math.abs(b)>180){$('invalid').hidden=false;return;}
  follow=true; Kalan.point(a,b); map.panTo([a,b],{animate:false}); $('sheet').close();
};
$('themeButton').onclick=()=>openPanel('themePanel','Thème de Kalan');
$('styles').onclick=()=>openPanel('stylePanel','Style de carte');
$('options').onclick=()=>openPanel('optionPanel','Localisation');
$('close').onclick=()=>$('sheet').close();
$('sheet').onclick=e=>{if(e.target===$('sheet')&&e.clientY<$('sheet').getBoundingClientRect().top)$('sheet').close();};
document.querySelectorAll('[data-style]').forEach(b=>b.onclick=()=>{Kalan.style(b.dataset.style);$('sheet').close();});
document.querySelectorAll('[data-speed]').forEach(b=>b.onclick=()=>Kalan.speed(Number(b.dataset.speed)));
document.querySelectorAll('[data-page]').forEach(b=>b.onclick=()=>page(b.dataset.page));
$('gps').onclick=()=>Kalan.action('gps'); $('connect').onclick=()=>state.vpn?Kalan.action('vpn'):Kalan.plan(state.lat,state.lon,false);
$('overlay').onclick=()=>Kalan.action('floating'); $('developer').onclick=()=>Kalan.action('developer');
$('google').onclick=()=>Kalan.action('google'); $('credit').onclick=()=>Kalan.action(layerName==='aerial'?'ign':'osm');
$('plus').onclick=()=>map.zoomIn(); $('minus').onclick=()=>map.zoomOut();
$('center').onclick=()=>{follow=true;map.panTo(marker.getLatLng());};
$('tileError').onclick=()=>{if(state.route!==0)drawLayer(state.style,true);};
function mountJoystick(){
  const template=$('joystickTemplate');
  template.after(template.content.cloneNode(true));
  const stick=$('stick'), knob=stick.querySelector('.knob'), toggle=$('showStick');
  toggle.checked=readLocal('showJoystick',false)===true;
  stick.hidden=!toggle.checked;
  toggle.onchange=()=>{
    releaseStick();
    stick.hidden=!toggle.checked;
    saveLocal('showJoystick',toggle.checked);
  };
  let pointer=null, timer=0, dx=0, dy=0, last=0;
  function vector(e){
    const r=stick.getBoundingClientRect(),x=(e.clientX-r.left-r.width/2)/30,y=(e.clientY-r.top-r.height/2)/30;
    const magnitude=Math.max(1,Math.hypot(x,y)); dx=x/magnitude; dy=y/magnitude;
    knob.style.transform='translate('+22*dx+'px,'+22*dy+'px)';
  }
  function step(){const now=performance.now();if(dx||dy)Kalan.move(dx,-dy,(now-last)/1000);last=now;}
  function releaseStick(){
    if(timer){clearInterval(timer);timer=0;Kalan.save();}
    pointer=null; dx=dy=0; knob.style.transform='';
  }
  stick.onpointerdown=e=>{
    if(pointer!==null)return;
    e.preventDefault(); follow=true;pointer=e.pointerId;stick.setPointerCapture(pointer);vector(e);last=performance.now();timer=setInterval(step,90);
  };
  stick.onpointermove=e=>{if(e.pointerId===pointer)vector(e);};
  stick.onpointerup=stick.onpointercancel=stick.onlostpointercapture=e=>{if(e.pointerId===pointer)releaseStick();};
  stick.onkeydown=e=>{
    const v={ArrowLeft:[-1,0],ArrowRight:[1,0],ArrowUp:[0,1],ArrowDown:[0,-1]}[e.key];
    if(v){e.preventDefault();follow=true;Kalan.move(v[0],v[1],.25);}
  };
  document.addEventListener('visibilitychange',()=>{if(document.hidden)releaseStick();});
  return releaseStick;
}
const releaseStick=window.desktopKalan?()=>{}:mountJoystick();
window.releaseStick=releaseStick;
window.kalanBack=()=>{if($('sheet').open){$('sheet').close();return true;}if(currentPage!=='atlas'){page('atlas');return true;}return false;};
let exitPlan;
function recentLatency(){
  const records=readLocal('exitMeasurements',[]);
  return Array.isArray(records)?records.filter(r=>r && Number.isFinite(r.ms) && r.time>Date.now()-86400000):[];
}
function rememberLatency(info){
  const match=info.match(/Sortie HTTPS observée · (.+?) · HTTPS (\d+) ms$/);
  if(!match || !/ · [A-Z]{2}$/.test(match[1]))return;
  const records=recentLatency();
  records.push({city:match[1],ms:Number(match[2]),time:Date.now()});
  saveLocal('exitMeasurements',records.slice(-128));
}
function updateCities(){
  const code=$('exitCountries').querySelector('input:checked').value,list=$('exitList');
  $('cityControl').hidden=!code;
  list.replaceChildren(new Option(code?'Toutes les villes du pays':'Aléatoire par circuit',String(code?exitPlan.countries[code]:-1)));
  const cities=exitPlan.choices.filter(c=>c.country===code).sort((a,b)=>a.city.localeCompare(b.city,'fr'));
  const records=recentLatency();
  for(const c of cities){
    const sample=records.filter(r=>r.city===c.label).sort((a,b)=>a.ms-b.ms)[0];
    list.add(new Option(c.city+(sample?' · '+sample.ms+' ms':''),String(c.id)));
  }
  list.selectedIndex=0;
  const wheel=$('cityWheel');
  wheel.replaceChildren(...Array.from(list.options,opt=>{
    const row=document.createElement('div');row.textContent=opt.text;return row;
  }));
  wheel.scrollTop=0;
  const best=records.filter(r=>!code || cities.some(c=>c.label===r.city)).sort((a,b)=>a.ms-b.ms)[0];
  $('bestExit').textContent=best?'Meilleure latence HTTPS mesurée sur 24 h · '+best.city+' · '+best.ms+' ms':'Latence HTTPS disponible après une connexion vérifiée.';
}
const wheel=$('cityWheel'),cityList=$('exitList');
function wheelRowHeight(){return wheel.firstElementChild?.offsetHeight || 44;}
wheel.onscroll=()=>{
  if(wheel.offsetHeight)cityList.selectedIndex=Math.min(cityList.length-1,Math.round(wheel.scrollTop/wheelRowHeight()));
};
wheel.onclick=e=>{
  const index=Array.from(wheel.children).indexOf(e.target);
  if(index>=0){cityList.selectedIndex=index;wheel.scrollTop=index*wheelRowHeight();}
};
cityList.onchange=()=>{wheel.scrollTop=cityList.selectedIndex*wheelRowHeight();};
$('exitCountry').onchange=updateCities;
window.offerExits=(p,manual)=>{
  if(!p){$('exitInfo').textContent='Catalogue des villes indisponible';return;}
  if(!manual && p.matched!==null){Kalan.connect(p.matched);return;}
  exitPlan=p;
  $('exitTarget').textContent='Repère GPS · '+p.target+(p.matched===null?' — aucun relais local répertorié.':'');
  $('catalogDate').textContent='Localisation IP estimée · catalogue du '+p.published.slice(0,10);
  const countries=$('exitCountries'),names=new Intl.DisplayNames(['fr'],{type:'region'});
  const codes=Object.keys(p.countries).sort((a,b)=>names.of(a).localeCompare(names.of(b),'fr'));
  countries.replaceChildren();
  for(const code of ['',...codes]){
    const row=document.createElement('label'),flag=document.createElement('span');
    flag.setAttribute('aria-hidden','true');
    flag.className='exit-flag';
    if(code){flag.dataset.code=code;}else{flag.textContent='🌐';}
    const radio=document.createElement('input');
    radio.type='radio';radio.name='exitCountry';radio.value=code;radio.checked=!code;
    row.append(flag,document.createTextNode(code?names.of(code):'Aléatoire par circuit'),radio);
    countries.append(row);
  }
  countries.scrollTop=0;
  updateCities();openPanel('exitPanel','Emplacement des sorties');
};
$('chooseExit').onclick=()=>state.vpn?showInfo('Sortie Tor',state.exit || 'Vérification de la sortie en cours…'):Kalan.plan(state.lat,state.lon,true);

$('exitPanel').onsubmit=e=>{e.preventDefault();if($('exitList').selectedIndex<0)return;$('sheet').close();Kalan.connect(Number($('exitList').value));};
if(window.desktopKalan){
  document.body.classList.add('desktop');
  const address=document.createElement('input');address.type='url';address.id='address';address.setAttribute('aria-label','Adresse du navigateur Kalan');address.value='https://check.torproject.org/';
  const label=document.createElement('label');label.textContent='Adresse de navigation';label.append(address);
  $('browse').before(label);label.hidden=true;
  new MutationObserver(()=>{label.hidden=$('browse').hidden;}).observe($('browse'),{attributes:true,attributeFilter:['hidden']});
  $('browse').onclick=()=>Kalan.browse(address.value.trim());
  $('developer').hidden=true;$('overlay').hidden=true;
  $('speedTitle').textContent='Vitesse de lecture du trajet';
  $('optionPanel').querySelector('p').textContent='La simulation fournit la position à la fenêtre de navigation Kalan sur ce PC.';
  $('trafficTitle').textContent='Règles du navigateur Kalan';
  $('vpnScope').textContent='Fenêtre de navigation Kalan';
  const status=document.createElement('p');status.id='pcError';status.setAttribute('role','alert');$('exitInfo').after(status);
  window.showKalanError=msg=>{status.textContent=msg;page('vpn');};
}
let lastTraffic=null;
const amount=(n,units)=>{let i=0;while(n>=1000 && i<units.length-1){n/=1000;i++;}return n.toLocaleString('fr',{maximumFractionDigits:1})+' '+units[i];};
setInterval(()=>{
  if(document.hidden || $('vpn').hidden || $('torMeters').hidden){lastTraffic=null;return;}
  const values=JSON.parse(Kalan.traffic() || 'null');
  if(!values)return;
  const now=performance.now();
  ['up','down'].forEach((key,i)=>{
    $(key+'Total').textContent=amount(values[i],['o','ko','Mo','Go','To']);
    $(key+'Rate').textContent=lastTraffic && values[i]>=lastTraffic.values[i]?amount(8000*(values[i]-lastTraffic.values[i])/(now-lastTraffic.time),['bit/s','kbit/s','Mbit/s','Gbit/s']):'—';
  });
  lastTraffic={values,time:now};
},1000);
Kalan.ready();
