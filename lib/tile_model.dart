/// Data model representing a single tile in the Mahjong game.
/// Each tile has a unique ID, position (x, y, z), and a type ID for matching.
class TileModel {
  /// Unique identifier for this tile
  final String id;

  /// X position in the grid (horizontal)
  int x;

  /// Y position in the grid (vertical)
  int y;

  /// Z position (layer/height in the pyramid)
  int z;

  /// Type ID for matching - tiles with same typeId can be matched
  /// This is mutable to allow shuffling without changing positions
  int typeId;

  TileModel({
    required this.id,
    required this.x,
    required this.y,
    required this.z,
    required this.typeId,
  });

  /// Converts this tile to a JSON map for serialization
  Map<String, dynamic> toJson() {
    return {
      'id': id,
      'x': x,
      'y': y,
      'z': z,
      'typeId': typeId,
    };
  }

  /// Creates a TileModel from a JSON map
  factory TileModel.fromJson(Map<String, dynamic> json) {
    return TileModel(
      id: json['id'] as String,
      x: json['x'] as int,
      y: json['y'] as int,
      z: json['z'] as int,
      typeId: json['typeId'] as int,
    );
  }

  @override
  String toString() {
    return 'TileModel(id: $id, x: $x, y: $y, z: $z, typeId: $typeId)';
  }
}