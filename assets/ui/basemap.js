'use strict';

function placeNameExpression(language) {
  const locale = new Intl.Locale(language);
  const expression = ['case'];
  function prefer(key, condition) {
    const value = ['get', key];
    const present = ['!=', ['coalesce', value, ''], ''];
    expression.push(condition ? ['all', condition, present] : present, value);
  }
  for (const tag of new Set([locale.baseName, locale.language])) prefer('name:' + tag);
  if (locale.maximize().script === 'Latn') {
    prefer('name:ja-Latn');
    prefer('name:ko-Latn');
    prefer('name:zh-Latn');
    prefer('name:latin', ['!', ['has', 'name:nonlatin']]);
    prefer('name:en');
    prefer('name:latin');
  }
  return [...expression, ['coalesce', ['get', 'name'], '']];
}

// Workers delegate tile reads to the page so Android intercepts them through
// the same native Tor-aware connection used for the catalog and raster maps.
maplibregl.addProtocol('kalanmap', async (request, controller) => {
  const path = request.url.slice('kalanmap://tiles/'.length);
  if (!/^[A-Za-z0-9_-]{1,64}\/\d+\/\d+\/\d+$/.test(path)) throw new Error('Tuile invalide');
  const response = await fetch('/tiles/vector/' + path, {signal:controller.signal});
  if (!response.ok) throw new Error('Tuile indisponible');
  return {data:await response.arrayBuffer()};
});

async function loadLocalizedMap(map, language, current, setLayer, fallback) {
  let layer;
  function useRaster() {
    if (!current() || (layer && tiles && tiles !== layer)) return;
    if (layer && map.hasLayer(layer)) map.removeLayer(layer);
    fallback();
  }
  try {
    const json = async path => {
      const response = await fetch(path);
      if (!response.ok) throw new Error('Carte indisponible');
      return response.json();
    };
    const [style, catalog] = await Promise.all([json('/ui/liberty.json'), json('/tiles/planet')]);
    if (!current()) return;
    const match = /^https:\/\/tiles\.openfreemap\.org\/planet\/([A-Za-z0-9_-]+)\/\{z\}\/\{x\}\/\{y\}\.pbf$/.exec(catalog.tiles[0]);
    if (!match) throw new Error('Catalogue de carte incompatible');
    style.sources.openmaptiles = {type:'vector', minzoom:catalog.minzoom, maxzoom:catalog.maxzoom,
      tiles:['kalanmap://tiles/' + match[1] + '/{z}/{x}/{y}']};
    style.sprite = location.origin + '/ui/symbols';
    for (const item of style.layers) {
      if (item.layout?.['text-field'] === '{name}') item.layout['text-field'] = placeNameExpression(language);
    }
    layer = L.maplibreGL({style, localFontFamily:'sans-serif', interactive:false, attributionControl:false});
    layer.addTo(map);
    setLayer(layer);
    const renderer = layer.getMaplibreMap();
    renderer.on('error', event => {
      if (!current()) return;
      if (event.sourceId || event.tile) {
        // Loading a raster layer here also lets older WebViews recover from
        // an unsupported vector decoder or an unavailable tile service.
        queueMicrotask(useRaster);
      }
    });
  } catch (error) {
    // A WebView without WebGL can still display the French raster basemap.
    if (layer && !layer.getMaplibreMap()) {
      layer.getContainer()?.remove();
      layer.onRemove = function() {};
    }
    useRaster();
  }
}
