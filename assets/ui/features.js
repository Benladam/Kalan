'use strict';
let drawing=false,routeLine, routePoints=readLocal('route',[]), favorites=readLocal('favorites',[]),appList=[],selectedApps=new Set(),cityTimer;
function readLocal(key,fallback){
  try{return JSON.parse(localStorage.getItem(key))||fallback;}catch{return fallback;}
}
function saveLocal(key,value){try{localStorage.setItem(key,JSON.stringify(value));}catch{}}
function drawRoute(){
  if(routeLine)routeLine.remove();
  routeLine=L.polyline(routePoints,{color:'#7048c1',weight:4}).addTo(map);
}
window.drawRoute=drawRoute;
window.addRoutePoint=p=>{
  if(!drawing)return false;
  if(routePoints.length<500){routePoints.push([p.lat,p.lng]);saveLocal('route',routePoints);drawRoute();}
  if(routePoints.length===500){drawing=false;notice('Trajet limité à 500 points.');}
  return true;
};
function notice(message){
  const label=document.getElementById('mapNotice');label.textContent=message;label.hidden=false;
  clearTimeout(notice.timer);notice.timer=setTimeout(()=>{label.hidden=true;},4500);
}
function buttonRow(label,onClick){
  const b=document.createElement('button');b.type='button';b.className='rowbtn';b.textContent=label;b.onclick=onClick;return b;
}
function place(lat,lon){
  drawing=false;follow=true;map.setView([lat,lon],Math.max(12,map.getZoom()));Kalan.point(lat,lon);$('sheet').close();
}
function listFavorites(){
  const list=$('favorites');list.replaceChildren();
  favorites.forEach((p,index)=>{
    const row=document.createElement('div');row.className='favrow';
    const pick=buttonRow(p.name,()=>place(p.lat,p.lon));
    const remove=buttonRow('×',()=>{favorites.splice(index,1);saveLocal('favorites',favorites);listFavorites();});
    remove.setAttribute('aria-label','Retirer '+p.name);row.append(pick,remove);list.append(row);
  });
}
window.cityResults=(term,results)=>{
  if(term!==$('cityQuery').value.trim())return;
  const list=$('cityResults');list.replaceChildren();
  for(const p of results)list.append(buttonRow(p.name,()=>place(p.lat,p.lon)));
  if(!results.length && term.length>=2)list.textContent='Aucune ville trouvée';
};
function showInfo(title,text,label,action){
  $('infoText').textContent=text;const b=$('infoAction');b.hidden=!label;b.textContent=label||'';b.onclick=action||null;
  if($('sheet').open)$('sheet').close();openPanel('infoPanel',title);
}
window.showCircuits=text=>showInfo('Circuits Tor',text,'Demander de nouveaux circuits',()=>Kalan.circuits(true));
window.refreshFeatures=(s,old)=>{
  const names={direct:'Direct',obfs4:'obfs4',snowflake:'Snowflake',custom:'Ponts personnels'};
  $('vpnOptions').textContent='Configurer le VPN · '+(names[s.bridge]||names.direct);
  $('autoVPN').checked=!!s.auto;$('verbose').checked=!!s.verbose;
  $('appsBtn').textContent=s.selectedOnly?'Applications protégées · '+s.appCount:'Toutes les applications protégées';
  $('appsBtn').disabled=s.vpn;$('applyBridge').disabled=s.vpn;
  $('circuitsBtn').disabled=s.route<=0;
  $('providerMode').value=s.providers||'both';$('providerMode').disabled=s.gps;
  $('routePlay').textContent=s.following?'Arrêter le trajet':'Lire le trajet';
  if(window.desktopKalan)document.body.classList.add('desktop');
  if((s.following||old?.following)&&map&&marker)follow=true;
};
function drawApps(){
  const text=$('appSearch').value.trim().toLowerCase(),list=$('appRows');
  list.replaceChildren();list.hidden=$('allApps').checked;
  if(list.hidden)return;
  for(const app of appList){
    if((app.system&&!$('systemApps').checked)||!(app.name+' '+app.id).toLowerCase().includes(text))continue;
    const label=document.createElement('label');label.className='checkrow';
    const box=document.createElement('input');box.type='checkbox';box.checked=selectedApps.has(app.id);
    box.onchange=()=>box.checked?selectedApps.add(app.id):selectedApps.delete(app.id);
    label.append(box,document.createTextNode(app.name));list.append(label);
  }
}
document.getElementById('vpnOptions').onclick=()=>{
  $('bridgeMode').value=state.bridge||'direct';$('customBridges').value=state.custom||'';$('bridgeMode').onchange();
  openPanel('vpnPanel','Configurer le VPN');
};
document.getElementById('bridgeMode').onchange=()=>{$('customBox').hidden=$('bridgeMode').value!=='custom';};
document.getElementById('applyBridge').onclick=()=>Kalan.bridge($('bridgeMode').value,$('customBridges').value);
document.getElementById('autoVPN').onchange=e=>Kalan.autoConnect(e.target.checked);
document.getElementById('verbose').onchange=e=>Kalan.verbose(e.target.checked);
document.getElementById('lockdown').onclick=()=>Kalan.action('vpnSettings');
document.getElementById('circuitsBtn').onclick=()=>Kalan.circuits(false);
document.getElementById('logsBtn').onclick=()=>showInfo('Journaux de Tor',Kalan.logs(),'Copier les journaux',()=>{Kalan.copyLogs();$('infoAction').textContent='Copié';});
document.getElementById('providerMode').onchange=e=>Kalan.providers(e.target.value);
document.getElementById('appsBtn').onclick=()=>{
  appList=JSON.parse(Kalan.apps());selectedApps=new Set(appList.filter(p=>p.selected).map(p=>p.id));
  $('allApps').checked=!state.selectedOnly;$('appSearch').value='';drawApps();openPanel('appsPanel','Applications protégées');
};
document.getElementById('allApps').onchange=drawApps;
document.getElementById('systemApps').onchange=drawApps;
document.getElementById('appSearch').oninput=drawApps;
document.getElementById('saveApps').onclick=()=>Kalan.routing(!$('allApps').checked,JSON.stringify([...selectedApps]));
document.getElementById('helpBtn').onclick=()=>showInfo('Aide et confidentialité',
  'L’emplacement du repère et les favoris restent sur cet appareil. Les fonds de carte en ligne reçoivent la zone affichée. Le bouton Maps transmet le point choisi à Google. Les villes de sortie Tor sont estimées à partir du catalogue public. Android signale aux applications que la position est simulée.',
  'Documentation Tor VPN ↗',()=>Kalan.action('torHelp'));
document.getElementById('places').onclick=()=>{
  listFavorites();$('routeEdit').textContent=drawing?'Terminer le dessin':'Dessiner un itinéraire';openPanel('placesPanel','Recherche et trajets');
};
document.getElementById('cityQuery').oninput=e=>{
  const q=e.target.value.trim();clearTimeout(cityTimer);$('cityResults').replaceChildren();
  if(q.length>=2)cityTimer=setTimeout(()=>Kalan.search(q),190);
};
document.getElementById('favorite').onclick=()=>{
  if(favorites.length>=100)return notice('Limite de 100 favoris.');
  if(favorites.some(p=>p.lat===state.lat&&p.lon===state.lon))return;
  favorites.push({name:state.lat.toFixed(5)+'°, '+state.lon.toFixed(5)+'°',lat:state.lat,lon:state.lon});
  saveLocal('favorites',favorites);listFavorites();
};
document.getElementById('routeEdit').onclick=()=>{
  drawing=!drawing;$('sheet').close();
  notice(drawing?'Touche la carte pour ajouter des étapes.':'Dessin terminé.');
};
document.getElementById('routeClear').onclick=()=>{
  drawing=false;routePoints=[];saveLocal('route',routePoints);drawRoute();if(state.following)Kalan.route('[]');
};
document.getElementById('routePlay').onclick=()=>{
  if(!state.following&&routePoints.length<2){$('sheet').close();notice('Ajoute au moins deux étapes au trajet.');return;}
  drawing=false;follow=true;
  if(!state.following)map.panTo(routePoints[0],{animate:false});
  Kalan.route(state.following?'[]':JSON.stringify(routePoints));$('sheet').close();
};
