// Shared bits for the tablet layout mockups (rendered to PNG by tools/render-mockups.ps1).
// Same palette and icons as the app (ui/Theme.kt, res/drawable): Okabe-Ito, and every state
// is shown with a shape + a word, never colour alone.
const ICON = {
  relay:  '<path fill="currentColor" d="M17,7H7c-2.76,0 -5,2.24 -5,5s2.24,5 5,5h10c2.76,0 5,-2.24 5,-5S19.76,7 17,7zM17,15c-1.66,0 -3,-1.34 -3,-3s1.34,-3 3,-3 3,1.34 3,3 -1.34,3 -3,3z"/>',
  fog:    '<path fill="currentColor" d="M15,5A7,7 0 0,1 15,19Z"/><path stroke="currentColor" stroke-width="1.8" stroke-linecap="round" d="M12.5,7.5L3,9.5M12.5,12L3,14M12.5,16.5L3,18.5"/><path stroke="currentColor" stroke-width="1.6" stroke-linecap="round" fill="none" d="M8,4.5c-1.6,1.7 1.6,3.3 0,5c-1.6,1.7 1.6,3.3 0,5c-1.6,1.7 1.6,3.3 0,5"/>',
  grips:  '<path stroke="currentColor" stroke-width="2" stroke-linecap="round" fill="none" d="M7,3c-2,2 2,4 0,6s2,4 0,6s2,4 0,6M12,3c-2,2 2,4 0,6s2,4 0,6s2,4 0,6M17,3c-2,2 2,4 0,6s2,4 0,6s2,4 0,6"/>',
  seat:   '<path fill="currentColor" d="M7.59,5.41c-0.78,-0.78 -0.78,-2.05 0,-2.83 0.78,-0.78 2.05,-0.78 2.83,0 0.78,0.78 0.78,2.05 0,2.83 -0.79,0.79 -2.05,0.79 -2.83,0zM6,16V7H4v9c0,2.76 2.24,5 5,5h6v-2H9c-1.66,0 -3,-1.34 -3,-3zM20,20.07L14.93,15H11.5v-3.68c1.4,1.15 3.6,2.16 5.5,2.16v-2.16c-1.66,0.02 -3.61,-0.87 -4.67,-2.04l-1.4,-1.55c-0.19,-0.21 -0.43,-0.38 -0.69,-0.5 -0.29,-0.14 -0.62,-0.23 -0.96,-0.23h-0.03C8.01,7 7,8.01 7,9.25V15c0,1.66 1.34,3 3,3h5.07l3.5,3.5L20,20.07z"/>',
  charge: '<path fill="currentColor" d="M4.5,4.5h4v2.5h-4zM15.5,4.5h4v2.5h-4z"/><path fill="currentColor" fill-rule="evenodd" d="M2,7h20v13H2zM13.5,8.5L8.5,14.6h3.2l-1.2,4.4l5,-6.1h-3.2z"/>',
  engine: '<path fill="currentColor" d="M13,3h-2v10h2V3zM17.83,5.17l-1.42,1.42C17.99,7.86 19,9.81 19,12c0,3.87 -3.13,7 -7,7s-7,-3.13 -7,-7c0,-2.19 1.01,-4.14 2.58,-5.42L6.17,5.17C4.23,6.82 3,9.26 3,12c0,4.97 4.03,9 9,9s9,-4.03 9,-9c0,-2.74 -1.23,-5.18 -3.17,-6.83z"/>',
  bell:   '<path fill="currentColor" d="M12,22c1.1,0 2,-0.9 2,-2h-4c0,1.1 0.9,2 2,2zM18,16v-5c0,-3.07 -1.63,-5.64 -4.5,-6.32V4c0,-0.83 -0.67,-1.5 -1.5,-1.5s-1.5,0.67 -1.5,1.5v0.68C7.64,5.36 6,7.92 6,11v5l-2,2v1h16v-1l-2,-2z"/>',
  home:   '<path fill="currentColor" d="M10 20v-6h4v6h5v-8h3L12 3 2 12h3v8z"/>',
  wrench: '<path fill="currentColor" d="M22.7 19l-9.1-9.1c.9-2.3.4-5-1.5-6.9-2-2-5-2.4-7.4-1.3L9 6 6 9 1.6 4.7C.4 7.1.9 10.1 2.9 12.1c1.9 1.9 4.6 2.4 6.9 1.5l9.1 9.1c.4.4 1 .4 1.4 0l2.3-2.3c.5-.4.5-1.1.1-1.4z"/>',
  place:  '<path fill="currentColor" d="M12 2C8.13 2 5 5.13 5 9c0 5.25 7 13 7 13s7-7.75 7-13c0-3.87-3.13-7-7-7zm0 9.5c-1.38 0-2.5-1.12-2.5-2.5s1.12-2.5 2.5-2.5 2.5 1.12 2.5 2.5-1.12 2.5-2.5 2.5z"/>',
  gear:   '<circle cx="12" cy="12" r="3.2" fill="none" stroke="currentColor" stroke-width="2.2"/><circle cx="12" cy="12" r="7.5" fill="none" stroke="currentColor" stroke-width="3.2" stroke-dasharray="3 2.9"/>',
  chev:   '<path fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" d="M9 6l6 6-6 6"/>',
};
function icon(name, size, cls) {
  return `<svg class="${cls || ''}" width="${size}" height="${size}" viewBox="0 0 24 24">${ICON[name]}</svg>`;
}
// The demo bike shown in every mockup: two outputs on, one held, one off.
const OUTPUTS = [
  { name: 'Fog lights',   icon: 'fog',    state: 'ON',      detail: 'on for 12 min' },
  { name: 'Heated grips', icon: 'grips',  state: 'WAITING', detail: 'waits for the engine' },
  { name: 'Heated seat',  icon: 'seat',   state: 'OFF',     detail: 'tap to turn on' },
  { name: 'Phone charger',icon: 'charge', state: 'ON',      detail: 'on for 47 min' },
];
// Side rail + top bar, identical in all three.
function frame(body) {
  return `
  <div class="rail">
    <div class="toggle">${icon('chev', 14)}</div>
    <div class="ri sel">${icon('home', 22)}</div>
    <div class="ri">${icon('wrench', 22)}</div>
    <div class="ri">${icon('place', 22)}</div>
    <div class="ri">${icon('gear', 22)}</div>
  </div>
  <div class="main">
    <div class="top"><span class="title">Vstrom</span><span class="chip">CONNECTED</span></div>
    ${body}
  </div>`;
}
