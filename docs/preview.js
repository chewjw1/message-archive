// The screenshots are ordinary links when the browser has no native dialog.
const viewer = document.getElementById('viewer');
if (typeof viewer.showModal === 'function') {
  const screens = [
    ['Conversations', 'images/browse.png', 'Find archived messages by contact or year.'],
    ['Group chats', 'images/browse-compact-dark.png', 'Five replies grouped together above separate chats in dark mode.'],
    ['Backup', 'images/ready.png', 'A preview of a backup with 12,400 items ready to save.'],
    ['Backup results', 'images/exceptions.png', 'Three skipped items and one awaiting confirmation from Gmail.'],
    ['Settings', 'images/settings.png', 'Settings for automatic backups, offline access and privacy.']
  ];
  const shot = document.getElementById('shot');
  let index = 0;
  function show(n) {
    index = (n + screens.length) % screens.length;
    const [title, src, alt] = screens[index];
    document.getElementById('shot-name').textContent = title + ' (' + (index + 1) + '/' + screens.length + ')';
    shot.src = src;
    shot.alt = alt;
  }
  document.querySelectorAll('.preview, .device').forEach(link => {
    link.addEventListener('click', event => {
      if (event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
      event.preventDefault();
      show(0);
      viewer.showModal();
    });
  });
  document.getElementById('prev').onclick = () => show(index - 1);
  document.getElementById('next').onclick = () => show(index + 1);
  viewer.addEventListener('keydown', event => {
    if (event.key === 'ArrowLeft') show(index - 1);
    if (event.key === 'ArrowRight') show(index + 1);
  });
  viewer.addEventListener('click', event => {
    if (event.target !== viewer) return;
    const rect = viewer.getBoundingClientRect();
    if (event.clientX < rect.left || event.clientX > rect.right ||
        event.clientY < rect.top || event.clientY > rect.bottom) viewer.close();
  });
}
