// Loaded only by the Windows integration-test build.
(async () => {
  const wait = async (test, label, ms = 15000) => {
    const until = Date.now() + ms;
    while (!test()) {
      if (Date.now() >= until) throw new Error(label);
      await new Promise(done => setTimeout(done, 200));
    }
  };
  try {
    await wait(() => typeof state !== 'undefined' && state, 'Initialisation de la carte');
    document.querySelector('nav [data-page=device]').click();
    $('newGuest').click();
    await wait(() => !$('exportGuest').hidden, 'Création du profil');
    const profile = {mac:$('guestMac').textContent, uuid:$('guestUuid').textContent};
    $('guestLibraryButton').click();
    $('guestName').value='Invité Windows';
    $('saveGuestProfile').requestSubmit(); $('close').click(); $('newGuest').click();
    await wait(() => $('guestUuid').textContent!==profile.uuid, 'Second profil');
    $('guestLibraryButton').click(); $('guestLibraryRows').querySelector('button').click();
    await wait(() => $('guestUuid').textContent===profile.uuid && $('guestMac').textContent===profile.mac, 'Restauration du profil');
    $('exportGuest').click();
    await wait(() => $('guestNotice').textContent.includes('Profil exporté'), 'Export du profil');
    Kalan.smokeEvent('profile', profile);
    document.querySelector('nav [data-page=atlas]').click();
    $('routesButton').click();
    routePoints=[[48.8566,2.3522],[48.8566,2.3622]];
    drawRoute();
    $('routeDirection').value='back';
    $('routePlay').click();
    await wait(() => state.following && state.targetStep===2 && state.lon>2.361, 'Sens inverse');
    $('routePause').click();
    await wait(() => state.paused, 'Pause');
    const held=state.lon;
    await new Promise(done=>setTimeout(done,1200));
    if(state.lon!==held) throw new Error('Déplacement pendant la pause');
    $('routePause').click();
    await wait(() => !state.paused && state.lon<held-0.000002, 'Reprise');
    $('routeStop').click();
    await wait(() => !state.following && state.gps, 'Arrêt du trajet');
    Kalan.point(48.8566,2.3522);
    await wait(() => state.lon===2.3522,'Retour à Paris');
    document.querySelector('nav [data-page=vpn]').click();
    $('chooseExit').click();
    await wait(() => $('sheet').open && !$('exitPanel').hidden, 'Liste des sorties');
    $('exitList').value='-1';
    $('exitPanel').requestSubmit();
    await wait(() => state.route > 0, 'Connexion Tor · '+state.network, 180000);
    $('address').value='https://check.torproject.org/api/ip';
    $('browse').click();
    await wait(() => state.browserOpen, 'Ouverture du navigateur');
    const poll = setInterval(() => Kalan.smokeRead(), 1200);
    setTimeout(() => clearInterval(poll), 90000);
  } catch (error) {
    Kalan.smokeEvent('error', String(error) + ' · ' + (state?.network || ''));
  }
})();
