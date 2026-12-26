// Resolve the bundled fixtures independently of the caller's working directory.
const path = require('node:path');
const samples = path.join(__dirname, '..', 'samples');
module.exports = {
  him: path.join(samples, 'him'),
  trips: path.join(samples, 'trips'),
  replay: path.join(samples, 'replay'),
  reports: path.join(samples, 'reports'),
};
