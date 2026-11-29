'use strict';
let drawing=false,routeLine, routePoints=readLocal('route',[]), favorites=readLocal('favorites',[]),appList=[],selectedApps=new Set(),cityTimer;
function readLocal(key,fallback){
  try{return JSON.parse(localStorage.getItem(key))||fallback;}catch{return fallback;}
}
function saveLocal(key,value){try{localStorage.setItem(key,JSON.stringify(value));return true;}catch{return false;}}
const themes = document.querySelectorAll('input[name=theme]');
const systemScheme = matchMedia('(prefers-color-scheme: dark)');
function applyTheme(){
  const mode = readLocal('theme', 'system');
  const selected = Array.from(themes).find(input => input.value === mode) || themes[0];
  selected.checked = true;
  const fromSystem = window.desktopKalan ? systemScheme.matches : Kalan.systemDark();
  const dark = selected.value === 'dark' || (selected.value === 'system' && fromSystem);
  document.documentElement.dataset.theme = dark ? 'dark' : 'light';
  if (!window.desktopKalan) Kalan.theme(selected.value);
}
for (const input of themes) input.onchange = () => { saveLocal('theme', input.value); applyTheme(); };
systemScheme.addEventListener('change', applyTheme);
applyTheme();

const fixForm = document.getElementById('fixOptions');
fixForm.oninput = () => { document.getElementById('fixFeedback').textContent = ''; };
window.measureSaved = () => { document.getElementById('fixFeedback').textContent = 'Mesure enregistrée.'; };
fixForm.onsubmit = event => {
  event.preventDefault();
  if (!fixForm.reportValidity()) return;
  const field = $('fixAltitude');
  Kalan.measure(field.value !== '', field.value === '' ? 0 : field.valueAsNumber, $('fixAccuracy').valueAsNumber);
};
function drawRoute(){
  if(routeLine)routeLine.remove();
  routeLine=L.polyline(routePoints,{color:'#7942b5',weight:4}).addTo(map);
  updateRouteStats();
  syncRouteControls();
}
window.drawRoute=drawRoute;
window.addRoutePoint=p=>{
  if(!drawing)return false;
  if(routePoints.length<500){routePoints.push([p.lat,p.lng]);saveLocal('route',routePoints);drawRoute();}
  if(routePoints.length===500){drawing=false;syncRouteControls();notice('Trajet limité à 500 points.');}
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
const confirmRenew = document.getElementById('confirmRenew');
confirmRenew.checked = readLocal('confirmRenew', false);
confirmRenew.onchange = () => saveLocal('confirmRenew', confirmRenew.checked);
function requestRenew(action) {
  if (!confirmRenew.checked) { action(); return; }
  const previous = Array.from($('sheet').children).find(node => node.id && !node.hidden);
  const title = $('sheetTitle').textContent;
  const back = () => openPanel(previous.id, title);
  $('cancelRenew').onclick = back;
  $('acceptRenew').onclick = () => { back(); action(); };
  openPanel('renewPanel', 'Renouveler les circuits ?');
}
window.showCircuits=text=>showInfo('Circuits Tor',text,'Demander de nouveaux circuits',()=>requestRenew(()=>Kalan.circuits(true)));
window.refreshFeatures=(s,old)=>{
  if (!old || old.speed !== s.speed) updateRouteStats();
  if (!old || old.accuracy !== s.accuracy || old.altitude !== s.altitude) {
    $('fixAccuracy').value = s.accuracy;
    $('fixAltitude').value = s.altitude ?? '';
  }
  const names={direct:'Direct',obfs4:'obfs4',snowflake:'Snowflake',custom:'Ponts personnels'};
  $('connectionText').textContent=s.bridge && s.bridge!=='direct'?'Pont · '+(names[s.bridge]||names.custom):'Directe au réseau Tor';
  $('scopeText').textContent=s.selectedOnly?s.appCount+' application'+(s.appCount===1?' sélectionnée':'s sélectionnées'):'Toutes les applications éligibles';
  $('scopeAccess').disabled=!!s.vpn;
  syncRouteControls();
  if (!window.desktopKalan) {
    $('launcher').value = s.launcher;
    $('appearance').textContent = 'Thème et icône · ' + $('launcher').selectedOptions[0].text;
  }
  if(document.activeElement!==$('customSpeed'))$('customSpeed').value=(s.speed*speedFactor()).toFixed(1);
  $('autoVPN').checked=!!s.auto;$('verbose').checked=!!s.verbose;
  $('appsBtn').textContent=s.selectedOnly?'Applications protégées · '+s.appCount:'Toutes les applications protégées';
  $('appsBtn').disabled=s.vpn;$('applyBridge').disabled=s.vpn;
  $('circuitsBtn').disabled=$('appCircuits').disabled=s.route<=0;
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
    const category = $('appCategory').value;
    if ((category==='browser' && !app.browser) || (category==='selected' && !selectedApps.has(app.id))) continue;
    if((category==='all'&&app.system&&!$('systemApps').checked)||!(app.name+' '+app.id).toLowerCase().includes(text))continue;
    const label=document.createElement('label');label.className='checkrow';
    const box=document.createElement('input');box.type='checkbox';box.checked=selectedApps.has(app.id);
    box.onchange=()=>{
      if (box.checked) selectedApps.add(app.id); else selectedApps.delete(app.id);
      if (category==='selected') drawApps();
    };
    label.append(box,document.createTextNode(app.name));list.append(label);
  }
}
document.getElementById('vpnOptions').onclick=()=>{
  if(!window.desktopKalan)$('dnsNotice').hidden=!Kalan.privateDns();
  $('bridgeMode').value=state.bridge||'direct';$('customBridges').value=state.custom||'';$('bridgeMode').onchange();
  openPanel('vpnPanel','Configurer le VPN');
};
document.getElementById('bridgeMode').onchange=()=>{$('customBox').hidden=$('bridgeMode').value!=='custom';};
document.getElementById('applyBridge').onclick=()=>Kalan.bridge($('bridgeMode').value,$('customBridges').value);
document.getElementById('autoVPN').onchange=e=>Kalan.autoConnect(e.target.checked);
document.getElementById('verbose').onchange=e=>Kalan.verbose(e.target.checked);
document.getElementById('lockdown').onclick=()=>Kalan.action('vpnSettings');
document.getElementById('circuitsBtn').onclick=()=>Kalan.circuits(false);
document.getElementById('appCircuits').onclick=()=>{
  const list=$('circuitOwner');list.replaceChildren();
  for(const app of JSON.parse(Kalan.circuitApps()))list.add(new Option(app.label,String(app.uid)));
  $('refreshOwner').disabled=$('renewOwner').disabled=!list.options.length;
  $('ownerPath').textContent=list.options.length?'Lecture des circuits…':'Aucune application observée pour le moment.';
  openPanel('appCircuitPanel','Circuits par application');
  if(list.options.length)Kalan.appCircuit(Number(list.value),false);
};
document.getElementById('circuitOwner').onchange=e=>{
  $('ownerPath').textContent='Lecture des circuits…';Kalan.appCircuit(Number(e.target.value),false);
};
document.getElementById('refreshOwner').onclick=()=>Kalan.appCircuit(Number($('circuitOwner').value),false);
document.getElementById('renewOwner').onclick=()=>{
  const uid = Number($('circuitOwner').value);
  requestRenew(() => Kalan.appCircuit(uid,true));
};
window.appCircuitResult=(uid,text)=>{if(String(uid)===$('circuitOwner').value)$('ownerPath').textContent=text;};
document.getElementById('logsBtn').onclick=()=>showInfo('Journaux de Tor',Kalan.logs(),'Copier les journaux',()=>{Kalan.copyLogs();$('infoAction').textContent='Copié';});
document.getElementById('providerMode').onchange=e=>Kalan.providers(e.target.value);
document.getElementById('appsBtn').onclick=()=>{
  appList=JSON.parse(Kalan.apps());selectedApps=new Set(appList.filter(p=>p.selected).map(p=>p.id));
  $('allApps').checked=!state.selectedOnly;$('appSearch').value='';drawApps();openPanel('appsPanel','Applications protégées');
};
document.getElementById('allApps').onchange=drawApps;
document.getElementById('systemApps').onchange=drawApps;
document.getElementById('appCategory').onchange=()=>{
  $('systemApps').disabled=$('appCategory').value!=='all';
  drawApps();
};
document.getElementById('appSearch').oninput=drawApps;
document.getElementById('saveApps').onclick=()=>Kalan.routing(!$('allApps').checked,JSON.stringify([...selectedApps]));
document.getElementById('helpBtn').onclick=()=>showInfo('Aide et confidentialité',
  'L’emplacement du repère et les favoris restent sur cet appareil. Les fonds de carte reçoivent la zone affichée. La recherche d’adresse envoie le texte à Photon. Le calcul à pied ou en voiture envoie les étapes à OSRM. Le bouton Maps transmet le point choisi à Google. Les villes de sortie Tor sont estimées à partir du catalogue public. Android signale aux applications que la position est simulée.',
  'Documentation Tor VPN ↗',()=>Kalan.action('torHelp'));
document.getElementById('notifications').onclick=()=>Kalan.action('notifications');
document.getElementById('battery').onclick=()=>Kalan.action('battery');
document.getElementById('licenses').onclick=()=>Kalan.action('licenses');
document.getElementById('voice').onclick=()=>Kalan.action('voice');
window.dictatedPlace=text=>{$('cityQuery').value=text;$('cityQuery').dispatchEvent(new Event('input'));};
document.getElementById('addressSearch').onclick=async()=>{
  const q=$('cityQuery').value.trim(),list=$('addressResults'),button=$('addressSearch');
  if(q.length<2){list.textContent='Saisis une adresse ou un lieu.';return;}
  button.disabled=true;list.textContent='Recherche…';
  try{
    const response=await fetch('/places?'+new URLSearchParams({q}));
    if(!response.ok)throw Error();
    const result=await response.json();
    if(q!==$('cityQuery').value.trim())return;
    list.replaceChildren();
    for(const feature of result.features.slice(0,7)){
      const [lon,lat]=feature.geometry.coordinates, p=feature.properties;
      if(!Number.isFinite(lat)||!Number.isFinite(lon)||Math.abs(lat)>90||Math.abs(lon)>180)continue;
      const name=[p.name,p.housenumber,p.street,p.city,p.country].filter(Boolean).join(' · ');
      list.append(buttonRow(name,()=>{place(lat,lon);$('savedName').value=name.slice(0,80);}));
    }
    if(!list.childElementCount)list.textContent='Aucune adresse trouvée.';
  }catch{if(q===$('cityQuery').value.trim())list.textContent='Recherche en ligne indisponible.';}
  finally{button.disabled=false;}
};
document.getElementById('launcher').onchange = e => Kalan.setLauncher(e.target.value);
document.getElementById('appearance').onclick = () => openPanel('themePanel','Thème de Kalan');
document.getElementById('report').onclick=()=>Kalan.action('report');
document.getElementById('bridgeDirectory').onclick=()=>Kalan.action('bridgeDirectory');
function speedFactor(){return $('speedUnit').value==='mph'?2.236936:3.6;}
document.getElementById('speedUnit').value=readLocal('speedUnit','kmh');
document.getElementById('speedUnit').onchange=()=>{saveLocal('speedUnit',$('speedUnit').value);$('customSpeed').value=(state.speed*speedFactor()).toFixed(1);};
document.getElementById('customSpeed').onchange=e=>{
  const speed=Math.round(e.target.valueAsNumber/speedFactor());
  if(speed>=1 && speed<=80)Kalan.speed(speed);
  e.target.value=((speed>=1 && speed<=80?speed:state.speed)*speedFactor()).toFixed(1);
};
document.getElementById('places').onclick=()=>{
  listFavorites();openPanel('placesPanel','Rechercher un lieu');
};
function openRoutes() {
  listRoutes();
  $('routeMessage').textContent='';
  $('routeEdit').textContent=drawing?'Terminer le dessin':'Dessiner un itinéraire';
  syncRouteControls();
  openPanel('routesPanel','Trajets');
}
document.getElementById('routesButton').onclick=openRoutes;
document.getElementById('searchRoutes').onclick=openRoutes;
document.getElementById('scopeAccess').onclick=()=> $('appsBtn').click();
document.getElementById('cityQuery').oninput=e=>{
  $('addressResults').replaceChildren();const q=e.target.value.trim();clearTimeout(cityTimer);$('cityResults').replaceChildren();
  if(q.length>=2)cityTimer=setTimeout(()=>Kalan.search(q),190);
};
document.getElementById('favorite').onclick=()=>{
  if(favorites.length>=100)return notice('Limite de 100 favoris.');
  if(favorites.some(p=>p.lat===state.lat&&p.lon===state.lon))return;
  favorites.push({name:$('savedName').value.trim()||state.lat.toFixed(5)+'°, '+state.lon.toFixed(5)+'°',lat:state.lat,lon:state.lon});
  saveLocal('favorites',favorites);listFavorites();
};
document.getElementById('routeEdit').onclick=()=>{
  drawing=!drawing;syncRouteControls();$('sheet').close();
  notice(drawing?'Touche la carte pour ajouter des étapes.':'Dessin terminé.');
};
document.getElementById('routeClear').onclick=()=>{
  drawing=false;routePoints=[];saveLocal('route',routePoints);drawRoute();if(state.following)Kalan.route('[]');
};
const routes=readLocal('savedRoutes',[]);
function listRoutes(){
  const list=$('routeLibrary');list.replaceChildren();
  routes.forEach((route,i)=>{
    const row=document.createElement('div');row.className='favrow';
    row.append(buttonRow(route.name,()=>{
      if(state.following)Kalan.route('[]');
      drawing=false;routePoints=route.points.map(p=>p.slice());saveLocal('route',routePoints);
      $('routeName').value=route.name;drawRoute();$('sheet').close();map.fitBounds(routeLine.getBounds(),{maxZoom:16});
    }));
    const remove=buttonRow('×',()=>{routes.splice(i,1);saveLocal('savedRoutes',routes);listRoutes();});
    remove.setAttribute('aria-label','Supprimer '+route.name);row.append(remove);list.append(row);
  });
}
document.getElementById('routeSave').onclick=()=>{
  if(routePoints.length<2 || routes.length>=50){$('routeMessage').textContent='Choisis au moins deux étapes. La bibliothèque contient au maximum 50 trajets.';return;}
  const name=$('routeName').value.trim()||'Trajet '+(routes.length+1);
  routes.push({name,points:routePoints.map(p=>p.slice())});saveLocal('savedRoutes',routes);listRoutes();
};
document.getElementById('routeMode').onchange=e=>{$('routeCompute').hidden=e.target.value==='line';};
document.getElementById('routeCompute').onclick=async()=>{
  const mode=$('routeMode').value, source=JSON.stringify(routePoints);
  if(routePoints.length<2 || routePoints.length>25 || state.following){$('routeMessage').textContent='Choisis entre 2 et 25 étapes avant la lecture.';return;}
  $('routeCompute').disabled=true;$('routeMessage').textContent='Calcul en cours…';
  try{
    const coords=routePoints.map(([lat,lon])=>lon.toFixed(5)+','+lat.toFixed(5)).join(';');
    const response=await fetch('/routing/'+mode+'/'+coords);
    if(!response.ok)throw Error();
    const data=await response.json(), points=data.routes?.[0]?.geometry?.coordinates;
    if(!Array.isArray(points)||points.length<2||points.some(p=>!Array.isArray(p)||p.length!==2||!Number.isFinite(p[0])||!Number.isFinite(p[1])||Math.abs(p[0])>180||Math.abs(p[1])>90))throw Error();
    if(points.length>500){$('routeMessage').textContent='Ce trajet dépasse 500 points. Choisis des étapes plus proches.';return;}
    if(source!==JSON.stringify(routePoints)||mode!==$('routeMode').value||state.following)return;
    routePoints=points.map(([lon,lat])=>[lat,lon]);saveLocal('route',routePoints);drawRoute();$('routeMessage').textContent='Trajet calculé · '+points.length+' points.';
  }catch{$('routeMessage').textContent='Aucun trajet disponible. Les étapes sont conservées.';}
  finally{$('routeCompute').disabled=false;}
};
document.getElementById('routePlay').onclick=()=>{
  if(!state.following&&routePoints.length<2){$('sheet').close();notice('Ajoute au moins deux étapes au trajet.');return;}
  drawing=false;follow=true;
  const path=$('routeDirection').value==='back' ? [...routePoints].reverse() : routePoints;
  if(!state.following)map.panTo(path[0],{animate:false});
  Kalan.route(state.following?'[]':JSON.stringify(path));$('sheet').close();
};

function syncRouteControls() {
  const playing=!!state?.following;
  $('routeBar').hidden=!drawing && !playing;
  $('routeUndo').hidden=$('routeDone').hidden=!drawing;
  $('routeUndo').disabled=routePoints.length===0;
  $('routePause').hidden=$('routeStop').hidden=!playing;
  $('routeEdit').disabled=$('routeDirection').disabled=playing;
  $('routePause').textContent=state?.paused?'Reprendre':'Pause';
  $('routeState').textContent=drawing?'Dessin du trajet':state?.paused?'Trajet en pause':'Lecture du trajet';
  $('routeProgress').textContent=drawing?routePoints.length+' étape'+(routePoints.length===1?'':'s'):
    playing?'Vers l’étape '+state.targetStep+' sur '+state.totalSteps:'';
}
document.getElementById('routePause').onclick=()=>Kalan.pauseRoute(!state.paused);
document.getElementById('routeStop').onclick=()=>Kalan.route('[]');
document.getElementById('routeUndo').onclick=()=>{
  if(!drawing || !routePoints.length)return;
  routePoints.pop();saveLocal('route',routePoints);drawRoute();
};
document.getElementById('routeDone').onclick=()=>{drawing=false;syncRouteControls();openRoutes();};

// Only generated guest identifiers are retained in the panel's local storage.
let guestProfile = readLocal('guestHardware', null);
function showGuest(profile) {
  guestProfile = profile;
  const available = !!profile?.mac && !!profile?.uuid;
  document.getElementById('guestValues').hidden = !available;
  document.getElementById('exportGuest').hidden = !available;
  document.getElementById('guestBoot').hidden = !available || !window.desktopKalan;
  document.getElementById('guestMac').textContent = available ? profile.mac : '';
  document.getElementById('guestUuid').textContent = available ? profile.uuid : '';
  document.getElementById('newGuest').textContent = available ? 'Créer un autre profil' : 'Créer un profil';
}
window.guestCreated = profile => {
  saveLocal('guestHardware', profile);
  showGuest(profile);
  window.guestMessage('Profil prêt à exporter.');
};
window.guestMessage = text => { document.getElementById('guestNotice').textContent = text; };
document.getElementById('newGuest').onclick = () => Kalan.createGuest();
document.getElementById('exportGuest').onclick = () => Kalan.exportGuest(JSON.stringify(guestProfile));
document.getElementById('wifiSettings').onclick = () => Kalan.action('wifiSettings');
if (window.desktopKalan) document.getElementById('wifiGuide').textContent =
  'Windows propose les adresses matérielles aléatoires dans les réglages Wi-Fi si la carte réseau les prend en charge.';
document.getElementById('guestBoot').onsubmit = event => {
  event.preventDefault();
  Kalan.bootGuest(JSON.stringify(guestProfile), document.getElementById('guestIso').value.trim());
};
showGuest(guestProfile);

const guestLibraryKey='guestLibrary.v1';
function guestEntries() {
  const entries=readLocal(guestLibraryKey,[]);
  return Array.isArray(entries) ? entries.filter(e=>typeof e?.name==='string' &&
    typeof e.profile?.mac==='string' && typeof e.profile?.uuid==='string') : [];
}
function drawGuestLibrary() {
  const list=guestEntries(), host=$('guestLibraryRows');
  host.replaceChildren();
  $('saveGuestProfile').hidden=!guestProfile;
  if(!list.length)host.textContent=guestProfile?'Aucun profil enregistré.':'Crée un profil pour l’enregistrer ici.';
  for (const entry of list) {
    const row=document.createElement('div');
    row.className='favrow';
    const restore=buttonRow(entry.name,()=>{
      if(!saveLocal('guestHardware',entry.profile)) {
        $('guestLibraryStatus').textContent='Stockage local indisponible.';return;
      }
      showGuest(entry.profile);$('sheet').close();
      window.guestMessage('Profil sélectionné pour le prochain démarrage de la machine virtuelle.');
    });
    const remove=buttonRow('×',()=>{
      if(!saveLocal(guestLibraryKey,guestEntries().filter(e=>e.profile.uuid!==entry.profile.uuid))) {
        $('guestLibraryStatus').textContent='Stockage local indisponible.';return;
      }
      $('guestLibraryStatus').textContent='Profil retiré de la bibliothèque.';drawGuestLibrary();
    });
    remove.setAttribute('aria-label','Retirer '+entry.name);
    row.append(restore,remove);host.append(row);
  }
}
document.getElementById('guestLibraryButton').onclick=()=>{
  $('guestName').value=guestEntries().find(e=>e.profile.uuid===guestProfile?.uuid)?.name||'';
  $('guestLibraryStatus').textContent='';
  drawGuestLibrary();openPanel('guestLibraryPanel','Profils matériels');
};
document.getElementById('saveGuestProfile').onsubmit=event=>{
  event.preventDefault();
  const name=$('guestName').value.trim();
  if(!guestProfile || !name)return;
  const list=guestEntries().filter(e=>e.profile.uuid!==guestProfile.uuid);
  if(list.some(e=>e.name.toLocaleLowerCase('fr')===name.toLocaleLowerCase('fr'))) {
    $('guestLibraryStatus').textContent='Ce nom est déjà utilisé.';return;
  }
  if(!saveLocal(guestLibraryKey,[...list,{name,profile:guestProfile}])) {
    $('guestLibraryStatus').textContent='Stockage local indisponible.';return;
  }
  drawGuestLibrary();$('guestLibraryStatus').textContent='Profil enregistré · '+name;
};

function updateRouteStats() {
  const output = document.getElementById('routeStats');
  output.hidden = routePoints.length < 2;
  if (output.hidden || !state) return;
  let meters = 0;
  for (let i = 1; i < routePoints.length; i++) {
    meters += L.latLng(routePoints[i - 1]).distanceTo(routePoints[i]);
  }
  const format = new Intl.NumberFormat(document.documentElement.lang, {maximumFractionDigits: 1});
  const distance = meters < 1000 ? Math.round(meters) + ' m' : format.format(meters / 1000) + ' km';
  const minutes = Math.ceil(meters / state.speed / 60);
  const time = minutes >= 60 ? Math.floor(minutes / 60) + ' h ' + minutes % 60 + ' min' : minutes + ' min';
  output.textContent = distance + ' · ' + time + ' à la vitesse de simulation';
}

const sessionKey = 'kalan.sessions.v1';
function savedSessions() {
  const list = readLocal(sessionKey, []);
  if (!Array.isArray(list)) return [];
  return list.filter(s => s && typeof s.name === 'string' && s.name.length > 0 && s.name.length <= 48 &&
    Number.isFinite(s.lat) && Math.abs(s.lat) <= 90 && Number.isFinite(s.lon) && Math.abs(s.lon) <= 180 &&
    Number.isInteger(s.speed) && s.speed >= 1 && s.speed <= 80 &&
    Number.isInteger(s.zoom) && s.zoom >= 2 && s.zoom <= 19 &&
    ['plan','night','aerial'].includes(s.style) && ['near','auto'].includes(s.exit));
}

function storeSessions(list) {
  try {
    localStorage.setItem(sessionKey, JSON.stringify(list));
    return true;
  } catch {
    $('sessionFeedback').textContent = 'Stockage local indisponible. La modification a échoué.';
    return false;
  }
}

function sessionDescription(s) {
  return s.lat.toFixed(4) + '°, ' + s.lon.toFixed(4) + '° · ' + labels[s.style] + ' · ' +
    new Intl.NumberFormat('fr', {maximumFractionDigits:1}).format(s.speed * speedFactor()) +
    ($('speedUnit').value === 'mph' ? ' mph' : ' km/h');
}

function applySession(s, connect) {
  if (connect && state.vpn) {
    $('sessionFeedback').textContent = 'Arrête la connexion Tor en cours pour choisir une autre sortie.';
    return;
  }
  drawing = false;
  follow = true;
  Kalan.point(s.lat, s.lon);
  Kalan.speed(s.speed);
  Kalan.style(s.style);
  map.setView([s.lat, s.lon], s.zoom, {animate:false});
  $('sheet').close();
  notice('Session appliquée · ' + s.name);
  if (connect) {
    if (s.exit === 'auto') Kalan.connect(-1);
    else Kalan.plan(s.lat, s.lon, false);
  }
}

function renderSessions() {
  const host = $('sessionList');
  const list = savedSessions();
  host.replaceChildren();
  if (!list.length) {
    host.textContent = 'Aucune session enregistrée.';
    return;
  }
  for (const session of list) {
    const card = document.createElement('article');
    const name = document.createElement('h4');
    name.textContent = session.name;
    const summary = document.createElement('p');
    summary.textContent = sessionDescription(session) + ' · ' +
      (session.exit === 'near' ? 'Tor près du repère' : 'Sortie automatique');
    const actions = document.createElement('div');
    const remove = buttonRow('Supprimer', () => {
      if (storeSessions(savedSessions().filter(s => s.name !== session.name))) {
        renderSessions();
        $('sessionFeedback').textContent = 'Session supprimée · ' + session.name;
      }
    });
    actions.append(buttonRow('Appliquer', () => applySession(session, false)),
      buttonRow('Appliquer et connecter Tor', () => applySession(session, true)), remove);
    card.append(name, summary, actions);
    host.append(card);
  }
}

document.getElementById('openSessions').onclick = () => {
  $('sessionFeedback').textContent = '';
  $('sessionSummary').textContent = sessionDescription(state);
  renderSessions();
  openPanel('sessionsPanel', 'Mes sessions');
};
document.getElementById('saveSession').onsubmit = event => {
  event.preventDefault();
  const name = $('sessionName').value.trim();
  const list = savedSessions();
  if (!name || list.some(s => s.name.toLocaleLowerCase('fr') === name.toLocaleLowerCase('fr'))) {
    $('sessionFeedback').textContent = name ? 'Ce nom existe déjà.' : 'Indique un nom pour la session.';
    $('sessionName').focus();
    return;
  }
  const entry = {name, lat:state.lat, lon:state.lon, speed:state.speed,
    zoom:map.getZoom(), style:state.style, exit:$('sessionExit').value};
  if (storeSessions([...list, entry])) {
    $('sessionName').value = '';
    renderSessions();
    $('sessionFeedback').textContent = 'Session enregistrée · ' + name;
  }
};
